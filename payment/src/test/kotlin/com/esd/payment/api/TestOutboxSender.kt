package com.esd.payment.api

import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxSender
import com.esd.outbox.OutboxUnavailableException
import com.esd.payment.storage.KafkaOutboxSender
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Component

// 테스트에만 있는 OutboxSender다. 실제 구현(KafkaOutboxSender)을 감싼다. 둘을 더한다.
//   FakeOrder.failResultWith가 0이 아니면 발행하지 않고 OutboxUnavailableException을 던진다. broker에 닿지 못하는 상황을 만든다.
//   발행한 뒤 가짜 order가 그 결과를 읽을 때까지 기다린다. Kafka는 발행과 반영이 따로라서,
//   그대로 두면 테스트가 응답 직후 주문의 상태를 확인할 때 아직 읽기 전일 수 있다.
@Primary
@Component
class TestOutboxSender(
    private val kafkaOutboxSender: KafkaOutboxSender,
) : OutboxSender {
    override fun send(message: OutboxMessage): String? {
        if (FakeOrder.failResultWith != 0) {
            throw OutboxUnavailableException(null)
        }
        val reply = kafkaOutboxSender.send(message)
        FakeOrder.awaitConsumed(message.id)
        return reply
    }
}
