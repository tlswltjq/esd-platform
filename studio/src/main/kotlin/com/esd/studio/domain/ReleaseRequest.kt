package com.esd.studio.domain

import java.time.Instant

// 출시 요청. 승인된 심사 요청의 스냅샷을 catalog에 출시한 기록이다.
data class ReleaseRequest(
    val id: ReleaseRequestId,
    val projectId: ProjectId,
    // 출시한 프로젝트 버전.
    val contentVersion: Long,
    val reviewRequestId: ReviewRequestId,
    val status: ReleaseStatus,
    val createdAt: Instant,
    // catalog가 출시를 저장한 시각.
    val releasedAt: Instant,
)

// catalog가 응답한 뒤에만 저장하므로 지금은 COMPLETED뿐이다. 비동기로 바꾸는 10단계에서 REQUESTED가 생긴다.
enum class ReleaseStatus {
    COMPLETED,
}

// 출시 요청의 결과. 같은 버전의 출시 요청이 이미 있으면 created가 false다.
data class RequestedRelease(
    val releaseRequest: ReleaseRequest,
    val created: Boolean,
)

// 승인된 심사 요청과 그 스냅샷(JSON).
class ApprovedReview(
    val reviewRequest: ReviewRequest,
    val snapshotJson: String,
)
