package com.esd.studio.api

import com.esd.studio.domain.InvalidReviewResultException
import com.esd.studio.domain.ReviewAlreadyDecidedException
import com.esd.studio.domain.ReviewRequestNotFoundException
import io.micrometer.core.instrument.MeterRegistry
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.common.TopicPartition
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.core.KafkaOperations
import org.springframework.kafka.listener.CommonErrorHandler
import org.springframework.kafka.listener.ConsumerRecordRecoverer
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.support.converter.JacksonJsonMessageConverter
import org.springframework.kafka.support.converter.RecordMessageConverter
import org.springframework.util.backoff.ExponentialBackOff
import tools.jackson.databind.json.JsonMapper

// Presentation 레이어. Kafka에서 읽는 쪽(Consumer)의 공통 설정이다. Consumer가 Business 호출만 하도록 나머지를 여기서 맡는다.
// 컨트롤러 쪽의 @RequestBody 변환과 ApiExceptionHandler에 해당한다.
@Configuration(proxyBeanMethods = false)
class ConsumerConfiguration {
    private val log = LoggerFactory.getLogger(javaClass)

    // 본문(JSON)을 Consumer의 인자 type(...Message)으로 바꾼다. HTTP와 같은 JsonMapper를 쓴다.
    // 바꾸지 못하면(JSON이 아님, 빠진 필드, 틀린 type) 변환 예외가 나고, 아래 error handler가 그 메시지를 넘긴다.
    @Bean
    fun kafkaMessageConverter(jsonMapper: JsonMapper): RecordMessageConverter = JacksonJsonMessageConverter(jsonMapper)

    // Consumer에서 예외가 났을 때의 규칙이다. 둘로 나눈다.
    //   다시 읽어도 결과가 같은 것 -> error 로그를 남기고 dead letter topic에 보관한 뒤 넘어간다. 발행한 서비스에 되돌려 보내지 않는다.
    //     변환 실패(spring-kafka가 기본으로 넘기는 예외다), 규칙에 맞지 않는 심사 결과, 없는 심사 요청, 이미 다른 결과가 남은 심사 요청.
    //     출시 결과와 거절은 예외를 내지 않는다. 없는 출시 요청이나 이미 끝난 요청이면 그대로 둔다.
    //   그 밖의 예외(DB에 닿지 못함 등) -> 같은 메시지를 다시 읽는다. 간격은 1초에서 시작해 두 배씩 늘리고 30초를 넘지 않는다.
    //     횟수 제한은 없다. 넘기면 그 결과가 사라져 심사 요청이나 출시 요청이 REQUESTED로 남기 때문이다.
    //     그동안 그 partition의 뒤 메시지는 기다린다. 순서를 지키려는 것이다.
    @Bean
    fun kafkaErrorHandler(kafkaOperations: KafkaOperations<Any, Any>, meterRegistry: MeterRegistry): CommonErrorHandler =
        DefaultErrorHandler(deadLetter(kafkaOperations, meterRegistry), ExponentialBackOff(1_000, 2.0).apply { maxInterval = 30_000 }).apply {
            addNotRetryableExceptions(
                InvalidReviewResultException::class.java,
                ReviewRequestNotFoundException::class.java,
                ReviewAlreadyDecidedException::class.java,
            )
        }

    // 넘기는 메시지를 dead letter topic에 보관한다(#464). 이름은 "<원래 topic>.dlt"다.
    //   본문과 key, header는 그대로 옮긴다. 원래 topic, partition, offset, 예외 이름이 header로 더해진다(kafka_dlt-...).
    //   stack trace는 싣지 않는다. 길고, 로그에 이미 있다.
    //   partition은 정하지 않는다(-1). dead letter topic의 partition 수가 원래 topic과 달라도 된다.
    //   보관(발행)에 실패하면 예외가 나고, 그 메시지는 넘기지 않고 다시 읽는다. broker가 받았다고 답할 때까지 기다린다.
    // 다시 처리하려면 원인을 고친 뒤 그 메시지를 본문 그대로 원래 topic에 다시 발행한다. 자동으로 하지 않는다.
    private fun deadLetter(kafkaOperations: KafkaOperations<Any, Any>, meterRegistry: MeterRegistry): ConsumerRecordRecoverer {
        val publisher = DeadLetterPublishingRecoverer(kafkaOperations) { record, _ -> TopicPartition(record.topic() + ".dlt", -1) }
        publisher.excludeHeader(DeadLetterPublishingRecoverer.HeaderNames.HeadersToAdd.EX_STACKTRACE)
        return ConsumerRecordRecoverer { record, e ->
            skip(record, e)
            publisher.accept(record, e)
            // 보관한 수를 topic별로 센다(지표 esd.consumer.dead.letter). 0보다 커지면 사람이 봐야 한다.
            meterRegistry.counter(DEAD_LETTER_COUNTER, "topic", record.topic()).increment()
        }
    }

    // 본문은 로그에 남기지 않는다. topic 안의 위치(partition, offset)로 찾는다. 이유는 가장 안쪽 예외의 이름이다.
    private fun skip(record: ConsumerRecord<*, *>, e: Exception) {
        val cause = generateSequence<Throwable>(e) { it.cause }.last()
        log.error(
            "메시지를 넘긴다. topic={} key={} partition={} offset={} reason={}",
            record.topic(), record.key(), record.partition(), record.offset(), cause.javaClass.simpleName,
        )
    }

    companion object {
        // dead letter topic에 보관한 메시지의 수. tag topic은 원래 topic이다.
        const val DEAD_LETTER_COUNTER = "esd.consumer.dead.letter"
    }
}
