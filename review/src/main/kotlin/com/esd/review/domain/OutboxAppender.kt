package com.esd.review.domain

import com.esd.outbox.OutboxStore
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
    // 방금 남긴 판정의 결과. payload는 studio의 POST /internal/review-results가 받는 본문과 같다.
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
}
