package com.esd.studio.domain

import com.esd.outbox.OutboxStore
import org.springframework.stereotype.Component

// Implement 레이어. 전달할 것을 outbox에 넣는다. 종류와 payload를 정하고, 저장은 outbox library(OutboxStore)가 한다.
// Business가 연 트랜잭션 안에서, 그 업무 변경과 함께 호출한다. 그래야 변경과 전달할 것이 함께 저장되거나 함께 사라진다.
// 그 트랜잭션이 commit되면 outbox library가 한 번 바로 전달해 본다. 넣은 시각은 요청을 만든 시각과 같게 한다.
// payload는 받는 서비스의 내부 API 본문 그대로다. 보내는 쪽(HttpOutboxSender)은 payload를 그대로 보낸다.
// 스냅샷은 이미 JSON으로 굳힌 것을 그대로 끼워 넣는다. DB에 저장한 것과 글자 하나 다르지 않게 보낸다.
// id는 접두어 + 16진수, 시각은 ISO-8601이라 따옴표나 역슬래시가 들어가지 않는다.
@Component
class OutboxAppender(
    private val outboxStore: OutboxStore,
) {
    // 방금 저장한 심사 요청. payload는 review의 POST /internal/review-requests가 받는 본문이다.
    fun appendReviewRequest(reviewRequest: ReviewRequest, snapshotJson: String) {
        val payload =
            """{"reviewRequestId":"${reviewRequest.id.value}","requestedAt":"${reviewRequest.createdAt}","snapshot":$snapshotJson}"""
        outboxStore.append(OutboxType.REVIEW_REQUEST.name, reviewRequest.projectId.value, payload, reviewRequest.createdAt)
    }

    // 방금 저장한 출시 요청. payload는 catalog의 POST /internal/releases가 받는 본문이다.
    // 스냅샷은 승인된 심사 요청의 것이다.
    fun appendReleaseRequest(releaseRequest: ReleaseRequest, snapshotJson: String) {
        val payload = """{"releaseRequestId":"${releaseRequest.id.value}","snapshot":$snapshotJson}"""
        outboxStore.append(OutboxType.RELEASE_REQUEST.name, releaseRequest.projectId.value, payload, releaseRequest.createdAt)
    }
}
