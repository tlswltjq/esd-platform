package com.esd.studio.storage

import com.esd.studio.domain.ProjectId
import com.esd.studio.domain.ReleaseRequest
import com.esd.studio.domain.ReleaseRequestId
import com.esd.studio.domain.ReleaseStatus
import com.esd.studio.domain.ReviewRequestId
import org.springframework.stereotype.Repository

// Data Access 레이어. 출시 요청의 저장소다. table release_request를 읽고 쓴다. domain 값을 받고 돌려준다.
@Repository
class ReleaseRequestRepository(
    private val releaseRequestJpaRepository: ReleaseRequestJpaRepository,
) {
    fun append(releaseRequest: ReleaseRequest) {
        releaseRequestJpaRepository.save(
            ReleaseRequestEntity(
                releaseRequestId = releaseRequest.id.value,
                projectId = releaseRequest.projectId.value,
                reviewRequestId = releaseRequest.reviewRequestId.value,
                contentVersion = releaseRequest.contentVersion,
                status = releaseRequest.status.name,
                createdAt = releaseRequest.createdAt,
                releasedAt = releaseRequest.releasedAt,
            ),
        )
    }

    fun find(releaseRequestId: ReleaseRequestId): ReleaseRequest? =
        releaseRequestJpaRepository.findById(releaseRequestId.value).orElse(null)?.toReleaseRequest()

    // 그 행을 잠그고 읽는다. 트랜잭션 안에서 쓴다. 결과(완료, 거절)를 적기 전에 쓴다.
    fun findForUpdate(releaseRequestId: ReleaseRequestId): ReleaseRequest? =
        releaseRequestJpaRepository.findWithLockByReleaseRequestId(releaseRequestId.value)?.toReleaseRequest()

    // 그 프로젝트의 출시 요청일 때만 돌려준다.
    fun find(releaseRequestId: ReleaseRequestId, projectId: ProjectId): ReleaseRequest? =
        releaseRequestJpaRepository.findByReleaseRequestIdAndProjectId(releaseRequestId.value, projectId.value)?.toReleaseRequest()

    // 그 버전에서 그 상태가 아닌 출시 요청. FAILED가 아닌 것은 많아야 하나다(uq_release_request_version_active).
    fun findByVersionExcept(projectId: ProjectId, contentVersion: Long, status: ReleaseStatus): ReleaseRequest? =
        releaseRequestJpaRepository.findByProjectIdAndContentVersionAndStatusNot(projectId.value, contentVersion, status.name)?.toReleaseRequest()

    // 가장 최근의 출시 요청. 없으면 null이다.
    fun findLatest(projectId: ProjectId): ReleaseRequest? =
        releaseRequestJpaRepository.findFirstByProjectIdOrderByCreatedAtDesc(projectId.value)?.toReleaseRequest()

    // 바뀔 수 있는 값(상태, 출시 시각)을 저장한다. 트랜잭션 안에서 쓴다.
    fun update(releaseRequest: ReleaseRequest) {
        val entity = releaseRequestJpaRepository.findById(releaseRequest.id.value).orElseThrow { IllegalStateException("출시 요청이 없다") }
        entity.status = releaseRequest.status.name
        entity.releasedAt = releaseRequest.releasedAt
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
