package com.esd.studio.domain

import com.esd.studio.storage.ReleaseRequestEntity
import com.esd.studio.storage.ReleaseRequestRepository
import org.springframework.stereotype.Component

// Implement 레이어. 출시 요청 조회를 맡는다.
@Component
class ReleaseRequestReader(
    private val releaseRequestRepository: ReleaseRequestRepository,
) {
    // 그 버전의 출시 요청. 프로젝트의 버전 하나에 많아야 하나다.
    fun find(projectId: ProjectId, contentVersion: Long): ReleaseRequest? =
        releaseRequestRepository.findByProjectIdAndContentVersion(projectId.value, contentVersion)?.toReleaseRequest()

    // 가장 최근의 출시 요청. 없으면 null이다.
    fun findLatest(projectId: ProjectId): ReleaseRequest? =
        releaseRequestRepository.findFirstByProjectIdOrderByCreatedAtDesc(projectId.value)?.toReleaseRequest()

    // 방금 저장했거나 이미 있다고 확인한 출시 요청을 읽는다. 없으면 흐름이 잘못된 것이라 예외다.
    fun get(releaseRequestId: ReleaseRequestId): ReleaseRequest =
        releaseRequestRepository.findById(releaseRequestId.value).orElseThrow { IllegalStateException("출시 요청이 없다") }.toReleaseRequest()

    // 그 프로젝트의 출시 요청 하나. 없으면(id의 모양이 틀렸거나 다른 프로젝트의 것인 경우 포함) ReleaseRequestNotFoundException이다.
    fun getOf(projectId: ProjectId, rawReleaseRequestId: String): ReleaseRequest {
        val releaseRequestId = ReleaseRequestId.parse(rawReleaseRequestId) ?: throw ReleaseRequestNotFoundException()
        return releaseRequestRepository.findByReleaseRequestIdAndProjectId(releaseRequestId.value, projectId.value)?.toReleaseRequest()
            ?: throw ReleaseRequestNotFoundException()
    }

    private fun ReleaseRequestEntity.toReleaseRequest(): ReleaseRequest = ReleaseRequest(
        id = ReleaseRequestId(releaseRequestId),
        projectId = ProjectId(projectId),
        reviewRequestId = ReviewRequestId(reviewRequestId),
        contentVersion = contentVersion,
        status = ReleaseStatus.valueOf(status),
        createdAt = createdAt,
        releasedAt = releasedAt,
    )
}
