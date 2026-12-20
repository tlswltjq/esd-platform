package com.esd.studio.api

import com.esd.studio.application.ReceiveReviewResult
import java.time.Instant
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

// Presentation 레이어. review가 발행한 심사의 판정 결과를 Kafka에서 읽어 Business에 넘긴다(consume = 받아서 처리하다).
// HTTP 요청 대신 Kafka 메시지가 들어오는 입구다. 컨트롤러처럼 Business를 한 번 호출하기만 한다.
//   본문(JSON)을 ReviewResultMessage로 바꾸는 일 -> Kafka의 message converter(ConsumerConfiguration). 컨트롤러의 @RequestBody 자리다.
//   넘길지 다시 읽을지 정하는 일              -> error handler(ConsumerConfiguration). 컨트롤러의 ApiExceptionHandler 자리다.
// 같은 결과가 두 번 올 수 있다(at-least-once). ReceiveReviewResult가 심사 요청 id에 멱등해서 두 번째는 그대로 둔다.
@Component
class ReviewResultConsumer(
    private val receiveReviewResult: ReceiveReviewResult,
) {
    @KafkaListener(topics = [TOPIC])
    fun consume(message: ReviewResultMessage) {
        receiveReviewResult.execute(message.reviewRequestId, message.status, message.decidedAt, message.rejectionReason)
    }

    companion object {
        // review가 판정 결과(APPROVED, REJECTED)를 발행하는 topic.
        const val TOPIC = "review.review-decided"
    }
}

// review가 발행하는 본문. 빠진 필드가 있거나 시각을 읽을 수 없으면 Consumer에 닿기 전에 변환에 실패하고, 그 메시지는 넘긴다.
class ReviewResultMessage(
    // studio가 만든 심사 요청 id(rvw_). review의 심사 id와 같은 값이다.
    val reviewRequestId: String,
    // APPROVED 또는 REJECTED.
    val status: String,
    // 심사자가 판정한 시각.
    val decidedAt: Instant,
    // 반려에만 있다.
    val rejectionReason: String?,
)
