package com.esd.license.api

import com.esd.license.domain.InvalidPaidOrderException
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
import tools.jackson.databind.cfg.CoercionAction
import tools.jackson.databind.cfg.CoercionInputShape
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.type.LogicalType

// Presentation 레이어. Kafka에서 읽는 쪽(Consumer)의 공통 설정이다. Consumer가 Business 호출만 하도록 나머지를 여기서 맡는다.
// 컨트롤러 쪽의 @RequestBody 변환과 ApiExceptionHandler에 해당한다.
@Configuration(proxyBeanMethods = false)
class ConsumerConfiguration {
    private val log = LoggerFactory.getLogger(javaClass)

    // 본문(JSON)을 Consumer의 인자 type(...Message)으로 바꾼다. HTTP와 같은 JsonMapper를 쓴다.
    // 바꾸지 못하면(JSON이 아님, 빠진 필드, 틀린 type) 변환 예외가 나고, 아래 error handler가 그 메시지를 넘긴다.
    // JSON의 type을 그대로 본다. Jackson은 기본으로 123을 "123"으로, "3"을 3으로, 3.7을 3으로 바꿔 받는데 여기서는 모두 변환 실패다.
    // 바꿔 받으면 type이 틀린 메시지가 구매분으로 저장되고, 뒤에 온 올바른 메시지는 같은 주문이라 버려진다.
    @Bean
    fun kafkaMessageConverter(jsonMapper: JsonMapper): RecordMessageConverter = JacksonJsonMessageConverter(
        jsonMapper.rebuild()
            .withCoercionConfig(LogicalType.Textual) {
                it.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                it.setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                it.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail)
            }
            .withCoercionConfig(LogicalType.Integer) {
                it.setCoercion(CoercionInputShape.String, CoercionAction.Fail)
                it.setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                it.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail)
            }
            .build(),
    )

    // Consumer에서 예외가 났을 때의 규칙이다. 둘로 나눈다.
    //   다시 읽어도 결과가 같은 것 -> error 로그를 남기고 dead letter topic에 보관한 뒤 넘어간다. order에 되돌려 보내지 않는다.
    //     변환 실패(spring-kafka가 기본으로 넘기는 예외다), 규칙에 맞지 않는 입력.
    //   그 밖의 예외(DB에 닿지 못함 등) -> 같은 메시지를 다시 읽는다. 간격은 1초에서 시작해 두 배씩 늘리고 30초를 넘지 않는다.
    //     횟수 제한은 없다. 넘기면 결제한 구매자의 구매분이 생기지 않기 때문이다.
    //     그동안 그 partition의 뒤 메시지는 기다린다. 순서를 지키려는 것이다.
    @Bean
    fun kafkaErrorHandler(kafkaOperations: KafkaOperations<Any, Any>): CommonErrorHandler =
        DefaultErrorHandler(deadLetter(kafkaOperations), ExponentialBackOff(1_000, 2.0).apply { maxInterval = 30_000 }).apply {
            addNotRetryableExceptions(InvalidPaidOrderException::class.java)
        }

    // 넘기는 메시지를 dead letter topic에 보관한다(#464). 이름은 "<원래 topic>.dlt"다.
    //   본문과 key, header는 그대로 옮긴다. 원래 topic, partition, offset, 예외 이름이 header로 더해진다(kafka_dlt-...).
    //   stack trace는 싣지 않는다. 길고, 로그에 이미 있다.
    //   partition은 정하지 않는다(-1). dead letter topic의 partition 수가 원래 topic과 달라도 된다.
    //   보관(발행)에 실패하면 예외가 나고, 그 메시지는 넘기지 않고 다시 읽는다. broker가 받았다고 답할 때까지 기다린다.
    // 다시 처리하려면 원인을 고친 뒤 그 메시지를 본문 그대로 원래 topic에 다시 발행한다. 자동으로 하지 않는다.
    private fun deadLetter(kafkaOperations: KafkaOperations<Any, Any>): ConsumerRecordRecoverer {
        val publisher = DeadLetterPublishingRecoverer(kafkaOperations) { record, _ -> TopicPartition(record.topic() + ".dlt", -1) }
        publisher.excludeHeader(DeadLetterPublishingRecoverer.HeaderNames.HeadersToAdd.EX_STACKTRACE)
        return ConsumerRecordRecoverer { record, e ->
            skip(record, e)
            publisher.accept(record, e)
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
}
