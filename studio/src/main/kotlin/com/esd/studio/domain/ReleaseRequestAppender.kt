package com.esd.studio.domain

import com.esd.studio.storage.ReleaseRequestEntity
import com.esd.studio.storage.ReleaseRequestRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 출시 요청 저장을 맡는다.
@Component
class ReleaseRequestAppender(
    private val releaseRequestRepository: ReleaseRequestRepository,
) {
    // 프로젝트의 지금 버전에 대한 새 출시 요청을 REQUESTED로 저장하고 돌려준다. approved는 그 버전을 승인한 심사 요청이다.
    fun append(project: Project, approved: ApprovedReview): ReleaseRequest {
        val releaseRequest = ReleaseRequest(
            id = ReleaseRequestId.generate(),
            projectId = project.id,
            reviewRequestId = approved.reviewRequestId,
            contentVersion = project.contentVersion,
            status = ReleaseStatus.REQUESTED,
            // DB(timestamptz)는 마이크로초까지 담는다. 처음 돌려주는 값과 다시 읽은 값이 같도록 미리 맞춘다.
            createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS),
            releasedAt = null,
        )
        releaseRequestRepository.save(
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
        return releaseRequest
    }
}
