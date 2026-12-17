package com.esd.studio.domain

import com.esd.studio.storage.ReleaseRequestEntity
import com.esd.studio.storage.ReleaseRequestRepository
import org.springframework.stereotype.Component

// Implement 레이어. 출시 요청 저장을 맡는다.
@Component
class ReleaseRequestAppender(
    private val releaseRequestRepository: ReleaseRequestRepository,
) {
    fun append(releaseRequest: ReleaseRequest) {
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
    }
}
