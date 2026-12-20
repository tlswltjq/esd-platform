package com.esd.studio.storage

import com.esd.outbox.KafkaOutboxPublisher
import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxSender
import com.esd.studio.domain.OutboxType
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

// Data Access 레이어. outbox library의 port OutboxSender의 Kafka 구현이다. outbox의 한 건을 종류에 맞는 topic에 발행한다.
// 발행 자체(key, header, broker의 답 기다리기, 예외 변환)는 library의 KafkaOutboxPublisher가 한다. 여기서는 topic만 고른다.
// 받는 쪽을 알지 못한다. 그 topic을 읽는 서비스가 받는다(지금은 심사 요청은 review, 출시 요청은 catalog).
// Kafka에는 받는 쪽의 거절(4xx)이 없다. broker가 받으면 발행된 것이다. 받는 쪽의 결과와 거절은 이벤트로 따로 온다.
@Component
class KafkaOutboxSender(
    private val kafkaOutboxPublisher: KafkaOutboxPublisher,
) : OutboxSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(message: OutboxMessage) {
        val topic = when (OutboxType.valueOf(message.type)) {
            OutboxType.REVIEW_REQUEST -> REVIEW_REQUESTED_TOPIC
            OutboxType.RELEASE_REQUEST -> RELEASE_REQUESTED_TOPIC
        }
        kafkaOutboxPublisher.publish(topic, message)
        log.info("outbox를 발행했다. type={} id={} topic={}", message.type, message.id, topic)
    }

    companion object {
        // 새 심사 요청과 그 스냅샷. key는 프로젝트 id다. 이름 규칙은 <발행 서비스>.<이벤트>다.
        const val REVIEW_REQUESTED_TOPIC = "studio.review-requested"

        // 출시 요청과 승인된 스냅샷. key는 프로젝트 id다. 한 프로젝트의 출시 요청은 넣은 순서대로 발행된다.
        const val RELEASE_REQUESTED_TOPIC = "studio.release-requested"
    }
}
