package com.esd.studio.domain

import java.time.Instant

// 출시 요청. 승인된 심사 요청 하나를 catalog에 넘기는 요청이다.
data class ReleaseRequest(
    val id: ReleaseRequestId,
    val projectId: ProjectId,
    // 출시한 스냅샷의 출처인 심사 요청.
    val reviewRequestId: ReviewRequestId,
    // 출시한 프로젝트 버전.
    val contentVersion: Long,
    val status: ReleaseStatus,
    val createdAt: Instant,
    // catalog가 출시를 저장한 시각. catalog가 완료 이벤트에 실어 보낸 값이다. COMPLETED가 되기 전에는 null이다.
    val releasedAt: Instant?,
)

// REQUESTED에서 COMPLETED나 FAILED로 한 번만 바뀐다.
enum class ReleaseStatus {
    // 저장했고 catalog의 결과를 기다린다. 요청은 outbox를 거쳐 Kafka에 발행된다.
    REQUESTED,

    // catalog가 출시를 상품에 반영했다.
    COMPLETED,

    // catalog가 거절했다(받을 수 없는 값, 다른 프로젝트가 쓰는 상품 코드).
    FAILED,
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

// 그런 출시 요청이 없다. id의 모양이 틀렸거나 다른 프로젝트의 것인 경우도 같다.
class ReleaseRequestNotFoundException : RuntimeException("RELEASE_REQUEST_NOT_FOUND")
