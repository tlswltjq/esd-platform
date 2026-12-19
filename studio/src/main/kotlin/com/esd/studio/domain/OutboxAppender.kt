package com.esd.studio.domain

import com.esd.outbox.OutboxStore
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 전달할 것을 outbox에 넣는다. 종류와 payload를 정하고, 저장은 outbox library(OutboxStore)가 한다.
// Business가 연 트랜잭션 안에서, 그 업무 변경과 함께 호출한다. 그래야 변경과 전달할 것이 함께 저장되거나 함께 사라진다.
@Component
class OutboxAppender(
    private val outboxStore: OutboxStore,
) {
    // 방금 저장한 심사 요청. payload는 review의 POST /internal/review-requests가 받는 본문과 같다.
    // 스냅샷은 이미 JSON으로 굳힌 것을 그대로 끼워 넣는다. DB에 저장한 것과 글자 하나 다르지 않게 보낸다.
    // id는 "rvw_" + 16진수, 시각은 ISO-8601이라 따옴표나 역슬래시가 들어가지 않는다.
    fun appendReviewRequest(reviewRequest: ReviewRequest, snapshotJson: String, now: Instant) {
        val payload =
            """{"reviewRequestId":"${reviewRequest.id.value}","requestedAt":"${reviewRequest.createdAt}","snapshot":$snapshotJson}"""
        outboxStore.append(OutboxType.REVIEW_REQUEST.name, reviewRequest.projectId.value, payload, now)
    }

    // 방금 저장한 출시 요청. payload에는 id만 넣는다. 스냅샷은 크고 바뀌지 않으므로 보낼 때 승인된 심사 요청에서 읽는다.
    fun appendReleaseRequest(releaseRequest: ReleaseRequest, now: Instant) {
        outboxStore.append(
            OutboxType.RELEASE_REQUEST.name,
            releaseRequest.projectId.value,
            releaseRequestPayload(releaseRequest.id),
            now,
        )
    }
}
