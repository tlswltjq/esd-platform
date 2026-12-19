package com.esd.outbox

import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.KafkaException
import org.springframework.kafka.core.KafkaTemplate

// outbox의 한 건을 Kafka topic에 발행한다(publish = 발행하다).
// 서비스의 OutboxSender 구현이 종류(type)에 맞는 topic을 골라 이 class를 호출한다. topic 이름은 업무라서 서비스가 정한다.
// spring-kafka를 의존성에 더한 서비스에만 bean으로 등록된다(OutboxKafkaAutoConfiguration).
//
// 보내는 것:
//   key    = outbox의 key. 같은 key는 같은 partition에 들어가 넣은 순서대로 읽힌다.
//   value  = payload 그대로.
//   header = event-id(outbox 행 id), event-type(종류), occurred-at(넣은 시각, ISO-8601).
//            받는 쪽은 event-id로 같은 이벤트를 두 번 받았는지 알 수 있다(at-least-once).
class KafkaOutboxPublisher(
    private val kafkaTemplate: KafkaTemplate<String, String>,
    // broker가 받았다고 답할 때까지 기다리는 시간.
    private val timeout: Duration = Duration.ofSeconds(5),
) {
    // broker가 받았다고 답할 때까지 기다린다. 답을 받아야 relay가 그 행을 발행된 것으로 적는다.
    // 받지 못했으면(연결 실패, 타임아웃, broker 오류) OutboxUnavailableException이다. relay가 간격을 두고 다시 발행한다.
    // 다시 발행하면 같은 이벤트가 두 번 들어갈 수 있다. event-id는 같다.
    fun publish(topic: String, message: OutboxMessage) {
        val record = ProducerRecord<String, String>(topic, message.key, message.payload)
        record.headers()
            .add(EVENT_ID, message.id.toByteArray(StandardCharsets.UTF_8))
            .add(EVENT_TYPE, message.type.toByteArray(StandardCharsets.UTF_8))
            .add(OCCURRED_AT, message.createdAt.toString().toByteArray(StandardCharsets.UTF_8))
        try {
            kafkaTemplate.send(record).get(timeout.toMillis(), TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            throw OutboxUnavailableException(e.cause ?: e)
        } catch (e: TimeoutException) {
            throw OutboxUnavailableException(e)
        } catch (e: KafkaException) {
            throw OutboxUnavailableException(e)
        } catch (e: org.springframework.kafka.KafkaException) {
            // 보내기 전에 실패했다(broker 정보를 받지 못한 경우 등).
            throw OutboxUnavailableException(e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw OutboxUnavailableException(e)
        }
    }

    companion object {
        const val EVENT_ID = "event-id"
        const val EVENT_TYPE = "event-type"
        const val OCCURRED_AT = "occurred-at"
    }
}
