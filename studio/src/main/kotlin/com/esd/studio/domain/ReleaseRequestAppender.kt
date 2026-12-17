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
    // catalog가 응답한 출시를 COMPLETED로 저장한다.
    fun appendCompleted(id: ReleaseRequestId, reviewRequest: ReviewRequest, releasedAt: Instant): ReleaseRequest {
        val releaseRequest = ReleaseRequest(
            id = id,
            projectId = reviewRequest.projectId,
            contentVersion = reviewRequest.contentVersion,
            reviewRequestId = reviewRequest.id,
            status = ReleaseStatus.COMPLETED,
            // DB(timestamptz)는 마이크로초까지 담는다.
            createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS),
            releasedAt = releasedAt.truncatedTo(ChronoUnit.MICROS),
        )
        releaseRequestRepository.save(
            ReleaseRequestEntity(
                releaseRequestId = releaseRequest.id.value,
                projectId = releaseRequest.projectId.value,
                contentVersion = releaseRequest.contentVersion,
                reviewRequestId = releaseRequest.reviewRequestId.value,
                status = releaseRequest.status.name,
                createdAt = releaseRequest.createdAt,
                releasedAt = releaseRequest.releasedAt,
            ),
        )
        return releaseRequest
    }
}
