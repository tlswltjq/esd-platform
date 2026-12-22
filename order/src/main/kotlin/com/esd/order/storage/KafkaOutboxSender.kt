package com.esd.order.storage

import com.esd.order.domain.OutboxType
import com.esd.outbox.KafkaOutboxPublisher
import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxSender
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

// Data Access 레이어. outbox library의 port OutboxSender의 Kafka 구현이다. outbox의 한 건을 종류에 맞는 topic에 발행한다.
// 발행 자체(key, header, broker의 답 기다리기, 예외 변환)는 library의 KafkaOutboxPublisher가 한다. 여기서는 topic만 고른다.
// 받는 쪽을 알지 못한다. 그 topic을 읽는 서비스가 받는다.
@Component
class KafkaOutboxSender(
    private val kafkaOutboxPublisher: KafkaOutboxPublisher,
) : OutboxSender {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(message: OutboxMessage) {
        val topic = when (OutboxType.valueOf(message.type)) {
            OutboxType.ORDER_PAID -> ORDER_PAID_TOPIC
        }
        kafkaOutboxPublisher.publish(topic, message)
        log.info("outbox를 발행했다. type={} id={} topic={}", message.type, message.id, topic)
    }

    companion object {
        // 주문이 결제됐다. key는 주문 id다. 이름 규칙은 <발행 서비스>.<이벤트>다.
        const val ORDER_PAID_TOPIC = "order.order-paid"
    }
}
