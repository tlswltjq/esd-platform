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
)

// 지금은 REQUESTED뿐이다. 결과(승인, 반려)는 review 단계에서 더한다.
enum class ReviewStatus {
    REQUESTED,
}

// 심사 요청의 결과. 진행 중인 요청이 이미 있어 그것을 돌려줬으면 created가 false다.
data class RequestedReview(
    val reviewRequest: ReviewRequest,
    val created: Boolean,
)
