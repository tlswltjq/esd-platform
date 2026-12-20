package com.esd.review.storage

import com.esd.outbox.KafkaOutboxPublisher
import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxSender
import com.esd.review.domain.OutboxType
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

// Data Access 레이어. outbox library의 port OutboxSender의 Kafka 구현이다. outbox의 한 건을 종류에 맞는 topic에 발행한다.
// 발행 자체(key, header, broker의 답 기다리기, 예외 변환)는 library의 KafkaOutboxPublisher가 한다. 여기서는 topic만 고른다.
// 받는 쪽을 알지 못한다. 그 topic을 읽는 서비스가 받는다(지금은 studio).
// Kafka에는 받는 쪽의 거절(4xx)이 없다. broker가 받으면 발행된 것이다.
@Component
class KafkaOutboxSender(
    private val kafkaOutboxPublisher: KafkaOutboxPublisher,
) : OutboxSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(message: OutboxMessage): String? {
        val topic = when (OutboxType.valueOf(message.type)) {
            OutboxType.REVIEW_RESULT -> REVIEW_DECIDED_TOPIC
            OutboxType.REVIEW_REQUEST_REJECTED -> REVIEW_REQUEST_REJECTED_TOPIC
        }
        kafkaOutboxPublisher.publish(topic, message)
        log.info("outbox를 발행했다. type={} id={} topic={}", message.type, message.id, topic)
        // 받는 쪽의 응답이 없다.
        return null
    }

    companion object {
        // 심사의 판정 결과(APPROVED, REJECTED). key는 심사 요청 id다. 이름 규칙은 <발행 서비스>.<이벤트>다.
        const val REVIEW_DECIDED_TOPIC = "review.review-decided"

        // 받을 수 없는 심사 요청의 거절. key는 심사 요청 id다.
        const val REVIEW_REQUEST_REJECTED_TOPIC = "review.review-request-rejected"
    }
}
