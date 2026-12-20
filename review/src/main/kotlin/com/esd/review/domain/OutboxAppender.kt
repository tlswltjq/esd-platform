package com.esd.review.domain

import com.esd.outbox.OutboxStore
import java.time.Instant
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Implement 레이어. 전달할 것을 outbox에 넣는다. 종류와 payload를 정하고, 저장은 outbox library(OutboxStore)가 한다.
// Business가 연 트랜잭션 안에서, 그 업무 변경과 함께 호출한다. 그래야 변경과 전달할 것이 함께 저장되거나 함께 사라진다.
// 그 트랜잭션이 commit되면 outbox library가 한 번 바로 전달해 본다. 남은 것은 relay가 전달한다.
@Component
class OutboxAppender(
    private val outboxStore: OutboxStore,
    private val jsonMapper: JsonMapper,
) {
    // 방금 남긴 판정의 결과. payload는 topic review.review-decided에 발행되는 본문이다.
    fun appendReviewResult(review: Review) {
        val decision = review.decision ?: throw IllegalStateException("판정이 없는 심사는 알리지 않는다")
        val payload = jsonMapper.writeValueAsString(
            linkedMapOf(
                "reviewRequestId" to review.id.value,
                "status" to review.status.name,
                "decidedAt" to decision.decidedAt.toString(),
                "rejectionReason" to decision.rejectionReason,
            ),
        )
        outboxStore.append(OutboxType.REVIEW_RESULT.name, review.id.value, payload, decision.decidedAt)
    }

    // 받을 수 없는 심사 요청의 거절. key는 심사 요청 id다. payload는 topic review.review-request-rejected에 발행되는 본문이다.
    // id는 접두어 + 16진수라 따옴표나 역슬래시가 들어가지 않는다.
    fun appendReviewRequestRejected(reviewRequestId: ReviewId, rejectedAt: Instant) {
        val payload = """{"reviewRequestId":"${reviewRequestId.value}","rejectedAt":"$rejectedAt"}"""
        outboxStore.append(OutboxType.REVIEW_REQUEST_REJECTED.name, reviewRequestId.value, payload, rejectedAt)
    }
}
