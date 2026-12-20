package com.esd.studio.api

import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxSender
import com.esd.outbox.OutboxUnavailableException
import com.esd.studio.storage.KafkaOutboxSender
import org.springframework.context.annotation.Primary
import org.springframework.stereotype.Component

// 테스트에만 있는 OutboxSender다. 실제 구현(KafkaOutboxSender)을 감싼다. 둘을 더한다.
//   가짜(FakeReview, FakeCatalog)의 failPublish가 true면 발행하지 않고 OutboxUnavailableException을 던진다. broker에 닿지 못하는 상황을 만든다.
//   발행한 뒤 가짜가 그 메시지를 읽을 때까지 기다린다. 출시 요청은 가짜 catalog가 발행한 결과를 studio가 읽을 때까지 기다린다.
//   Kafka는 발행과 수신이 따로라서, 그대로 두면 테스트가 응답 직후 결과를 확인할 때 아직 읽기 전일 수 있다.
@Primary
@Component
class TestOutboxSender(
    private val kafkaOutboxSender: KafkaOutboxSender,
) : OutboxSender {
    override fun send(message: OutboxMessage) {
        val release = message.type == "RELEASE_REQUEST"
        if (if (release) FakeCatalog.failPublish else FakeReview.failPublish) {
            throw OutboxUnavailableException(null)
        }
        kafkaOutboxSender.send(message)
        if (release) FakeCatalog.awaitAnswered(message.id) else FakeReview.awaitConsumed(message.id)
    }
}
