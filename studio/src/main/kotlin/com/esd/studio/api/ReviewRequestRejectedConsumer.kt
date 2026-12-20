package com.esd.studio.api

import com.esd.studio.application.FailReviewRequest
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

// Presentation 레이어. review가 "이 심사 요청은 받을 수 없다"고 발행한 거절을 Kafka에서 읽어 Business에 넘긴다.
// HTTP일 때는 review의 4xx 응답으로 알았다. Kafka에는 응답이 없어서 거절이 이벤트로 되돌아온다(#422의 7번).
// 본문 변환과 오류 규칙은 ConsumerConfiguration에 있다. 여기서는 Business를 한 번 호출하기만 한다.
// 같은 거절이 두 번 올 수 있다(at-least-once). FailReviewRequest는 REQUESTED인 요청만 바꿔서 두 번째는 그대로 둔다.
@Component
class ReviewRequestRejectedConsumer(
    private val failReviewRequest: FailReviewRequest,
) {
    @KafkaListener(topics = [TOPIC])
    fun consume(message: ReviewRequestRejectedMessage) {
        failReviewRequest.execute(message.reviewRequestId)
    }

    companion object {
        // review가 받을 수 없는 심사 요청을 알리는 topic.
        const val TOPIC = "review.review-request-rejected"
    }
}

// review가 발행하는 본문. 심사 요청 id가 없으면 Consumer에 닿기 전에 변환에 실패하고, 그 메시지는 넘긴다.
// rejectedAt 같은 다른 필드는 쓰지 않아 읽지 않는다.
class ReviewRequestRejectedMessage(
    val reviewRequestId: String,
)
