package com.esd.studio.api

import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxSender
import com.esd.outbox.OutboxUnavailableException
import com.esd.studio.storage.KafkaOutboxSender
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Component

// 테스트에만 있는 OutboxSender다. 실제 구현(KafkaOutboxSender)을 감싼다. 심사 요청(REVIEW_REQUEST)에 둘을 더한다.
//   FakeReview.failPublish가 true면 발행하지 않고 OutboxUnavailableException을 던진다. broker에 닿지 못하는 상황을 만든다.
//   발행한 뒤 가짜 review가 그 요청을 읽을 때까지 기다린다. Kafka는 발행과 수신이 따로라서,
//   그대로 두면 테스트가 응답 직후 받은 요청을 확인할 때 아직 읽기 전일 수 있다.
// 출시 요청(RELEASE_REQUEST)은 그대로 넘긴다.
@Primary
@Component
class TestOutboxSender(
    private val kafkaOutboxSender: KafkaOutboxSender,
) : OutboxSender {
    override fun send(message: OutboxMessage): String? {
        if (message.type != "REVIEW_REQUEST") {
            return kafkaOutboxSender.send(message)
        }
        if (FakeReview.failPublish) {
            throw OutboxUnavailableException(null)
        }
        val reply = kafkaOutboxSender.send(message)
        FakeReview.awaitConsumed(message.id)
        return reply
    }
}
