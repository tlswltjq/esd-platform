package com.esd.studio.api

import com.esd.studio.application.CompleteReleaseRequest
import java.time.Instant
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

// Presentation 레이어. catalog가 "이 출시를 상품에 반영했다"고 발행한 완료를 Kafka에서 읽어 Business에 넘긴다.
// HTTP일 때는 catalog의 응답으로 알았다. Kafka에는 응답이 없어서 결과가 이벤트로 되돌아온다(#422의 7번).
// 본문 변환과 오류 규칙은 ConsumerConfiguration에 있다. 여기서는 Business를 한 번 호출하기만 한다.
// 같은 완료가 두 번 올 수 있다(at-least-once). CompleteReleaseRequest는 REQUESTED인 요청만 바꿔서 두 번째는 그대로 둔다.
@Component
class ReleaseCompletedConsumer(
    private val completeReleaseRequest: CompleteReleaseRequest,
) {
    @KafkaListener(topics = [TOPIC])
    fun consume(message: ReleaseCompletedMessage) {
        completeReleaseRequest.execute(message.releaseRequestId, message.releasedAt)
    }

    companion object {
        // catalog가 출시 완료를 알리는 topic.
        const val TOPIC = "catalog.release-completed"
    }
}

// catalog가 발행하는 본문. 필드가 빠졌거나 시각을 읽을 수 없으면 Consumer에 닿기 전에 변환에 실패하고, 그 메시지는 넘긴다.
class ReleaseCompletedMessage(
    val releaseRequestId: String,
    // catalog가 출시를 저장한 시각.
    val releasedAt: Instant,
)
