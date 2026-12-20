package com.esd.studio.storage

import com.esd.outbox.KafkaOutboxPublisher
import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxSender
import com.esd.studio.domain.OutboxType
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

// Data Access 레이어. outbox library의 port OutboxSender의 구현이다. outbox의 한 건을 종류에 맞는 곳으로 보낸다.
//   REVIEW_REQUEST  -> Kafka topic studio.review-requested에 발행한다. 그 topic을 읽는 서비스가 받는다(지금은 review).
//   RELEASE_REQUEST -> 아직 HTTP다. HttpReleaseRequestSender에 넘긴다. Kafka로 옮기면 여기서 발행한다(#450).
// 발행 자체(key, header, broker의 답 기다리기, 예외 변환)는 library의 KafkaOutboxPublisher가 한다. 여기서는 topic만 고른다.
// Kafka에는 받는 쪽의 거절(4xx)이 없다. broker가 받으면 발행된 것이다. 받는 쪽이 거절하면 거절 이벤트가 따로 온다.
@Component
class KafkaOutboxSender(
    private val kafkaOutboxPublisher: KafkaOutboxPublisher,
    private val httpReleaseRequestSender: HttpReleaseRequestSender,
) : OutboxSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(message: OutboxMessage): String? = when (OutboxType.valueOf(message.type)) {
        OutboxType.REVIEW_REQUEST -> {
            kafkaOutboxPublisher.publish(REVIEW_REQUESTED_TOPIC, message)
            log.info("outbox를 발행했다. type={} id={} topic={}", message.type, message.id, REVIEW_REQUESTED_TOPIC)
            // 받는 쪽의 응답이 없다.
            null
        }
        OutboxType.RELEASE_REQUEST -> httpReleaseRequestSender.send(message)
    }

    companion object {
        // 새 심사 요청과 그 스냅샷. key는 프로젝트 id다. 이름 규칙은 <발행 서비스>.<이벤트>다.
        const val REVIEW_REQUESTED_TOPIC = "studio.review-requested"
    }
}
