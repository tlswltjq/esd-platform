package com.esd.studio.domain

import java.time.Instant

// 출시 요청. 승인된 심사 요청 하나를 catalog에 넘긴 기록이다.
data class ReleaseRequest(
    val id: ReleaseRequestId,
    val projectId: ProjectId,
    // 출시한 스냅샷의 출처인 심사 요청.
    val reviewRequestId: ReviewRequestId,
    // 출시한 프로젝트 버전.
    val contentVersion: Long,
    val status: ReleaseStatus,
    val createdAt: Instant,
    // catalog가 출시를 저장한 시각. catalog의 응답 값이다.
    val releasedAt: Instant,
)

// catalog가 동기로 응답하므로 저장되는 상태는 COMPLETED뿐이다.
enum class ReleaseStatus {
    COMPLETED,
}

// 출시 요청의 결과. 같은 버전의 출시 요청이 이미 있어 그것을 돌려줬으면 created가 false다.
data class RequestedRelease(
    val releaseRequest: ReleaseRequest,
    val created: Boolean,
)

// 승인된 심사 요청과 그 스냅샷(JSON). 출시할 때 스냅샷을 그대로 catalog에 넘긴다.
class ApprovedReview(
    val reviewRequestId: ReviewRequestId,
    val snapshotJson: String,
)
