package com.esd.studio.domain

import java.time.Instant

// 심사 요청. 요청한 시점의 내용은 스냅샷으로 굳혀 저장한다(ReviewRequestAppender).
data class ReviewRequest(
    val id: ReviewRequestId,
    val projectId: ProjectId,
    // 요청한 시점의 프로젝트 버전.
    val contentVersion: Long,
    val buildId: BuildId,
    val status: ReviewStatus,
    val createdAt: Instant,
    // 아래 둘은 review가 결과를 알린 뒤에 있다. 반려 사유는 반려에만 있다.
    val decidedAt: Instant? = null,
    val rejectionReason: String? = null,
)

// REQUESTED에서 한 번만 바뀐다. review가 알린 결과(APPROVED, REJECTED)나 FAILED로 간다.
enum class ReviewStatus {
    REQUESTED,
    APPROVED,
    REJECTED,

    // review가 이 요청을 4xx로 거절했다. 심사받지 못한 채 끝났다. 창작자는 다시 요청할 수 있다.
    FAILED,
}

// review가 알린 심사 결과. 검증을 거친 값이다(ReviewResultValidator).
data class ReviewResult(
    val reviewRequestId: ReviewRequestId,
    // APPROVED 또는 REJECTED.
    val status: ReviewStatus,
    // review에서 심사자가 판정한 시각.
    val decidedAt: Instant,
    val rejectionReason: String?,
)

// 심사 요청의 결과. 진행 중인 요청이 이미 있어 그것을 돌려줬으면 created가 false다.
data class RequestedReview(
    val reviewRequest: ReviewRequest,
    val created: Boolean,
)
