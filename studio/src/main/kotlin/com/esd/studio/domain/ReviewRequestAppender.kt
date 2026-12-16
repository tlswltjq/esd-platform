package com.esd.studio.domain

import com.esd.studio.storage.ReviewRequestEntity
import com.esd.studio.storage.ReviewRequestRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Implement 레이어. 심사 요청 저장을 맡는다. 요청 시점의 내용을 스냅샷(JSON)으로 굳혀 함께 저장한다.
@Component
class ReviewRequestAppender(
    private val reviewRequestRepository: ReviewRequestRepository,
    private val jsonMapper: JsonMapper,
) {
    // 저장한 심사 요청과, 함께 저장한 스냅샷(JSON)을 돌려준다. review에 넘길 때 같은 글자를 보내려고 스냅샷도 돌려준다.
    fun append(project: Project, build: Build): AppendedReviewRequest {
        val reviewRequest = ReviewRequest(
            id = ReviewRequestId.generate(),
            projectId = project.id,
            contentVersion = project.contentVersion,
            buildId = build.id,
            status = ReviewStatus.REQUESTED,
            // DB(timestamptz)는 마이크로초까지 담는다. 처음 돌려주는 값과 다시 읽은 값이 같도록 미리 맞춘다.
            createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS),
        )
        val snapshotJson = jsonMapper.writeValueAsString(ReviewSnapshot.of(project, build))
        reviewRequestRepository.save(
            ReviewRequestEntity(
                reviewRequestId = reviewRequest.id.value,
                projectId = project.id.value,
                contentVersion = reviewRequest.contentVersion,
                buildId = build.id.value,
                snapshot = snapshotJson,
                status = reviewRequest.status.name,
                createdAt = reviewRequest.createdAt,
            ),
        )
        return AppendedReviewRequest(reviewRequest, snapshotJson)
    }
}

class AppendedReviewRequest(
    val reviewRequest: ReviewRequest,
    val snapshotJson: String,
)
