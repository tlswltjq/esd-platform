package com.esd.studio.domain

import com.esd.studio.storage.ReleaseRequestEntity
import com.esd.studio.storage.ReleaseRequestRepository
import org.springframework.stereotype.Component

// Implement 레이어. 출시 요청 조회를 맡는다.
@Component
class ReleaseRequestReader(
    private val releaseRequestRepository: ReleaseRequestRepository,
) {
    // 그 버전의 출시 요청. 버전 하나에 많아야 하나다.
    fun find(projectId: ProjectId, contentVersion: Long): ReleaseRequest? =
        releaseRequestRepository.findByProjectIdAndContentVersion(projectId.value, contentVersion)?.toReleaseRequest()

    // 가장 높은 버전의 출시 요청. 없으면 null이다.
    fun findLatest(projectId: ProjectId): ReleaseRequest? =
        releaseRequestRepository.findFirstByProjectIdOrderByContentVersionDesc(projectId.value)?.toReleaseRequest()

    private fun ReleaseRequestEntity.toReleaseRequest(): ReleaseRequest = ReleaseRequest(
        id = ReleaseRequestId(releaseRequestId),
        projectId = ProjectId(projectId),
        contentVersion = contentVersion,
        reviewRequestId = ReviewRequestId(reviewRequestId),
        status = ReleaseStatus.valueOf(status),
        createdAt = createdAt,
        releasedAt = releasedAt,
    )
}
