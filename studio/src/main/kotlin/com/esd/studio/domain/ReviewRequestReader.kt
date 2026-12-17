package com.esd.studio.domain

import com.esd.studio.storage.ReviewRequestEntity
import com.esd.studio.storage.ReviewRequestRepository
import org.springframework.stereotype.Component

// Implement 레이어. 심사 요청 조회를 맡는다.
@Component
class ReviewRequestReader(
    private val reviewRequestRepository: ReviewRequestRepository,
) {
    // 진행 중인(결과가 나오지 않은) 심사 요청. 프로젝트 하나에 많아야 하나다.
    fun findActive(projectId: ProjectId): ReviewRequest? =
        reviewRequestRepository.findFirstByProjectIdAndStatus(projectId.value, ReviewStatus.REQUESTED.name)
            ?.toReviewRequest()

    // 가장 최근의 심사 요청. 없으면 null이다.
    fun findLatest(projectId: ProjectId): ReviewRequest? =
        reviewRequestRepository.findFirstByProjectIdOrderByCreatedAtDesc(projectId.value)?.toReviewRequest()

    // 그 버전이 승인된 심사 요청과 스냅샷. 없으면 null이다.
    fun findApproved(projectId: ProjectId, contentVersion: Long): ApprovedReview? =
        reviewRequestRepository.findFirstByProjectIdAndContentVersionAndStatusOrderByCreatedAtDesc(
            projectId.value,
            contentVersion,
            ReviewStatus.APPROVED.name,
        )?.let { ApprovedReview(ReviewRequestId(it.reviewRequestId), it.snapshot) }

    // 결과를 적은 직후에 그 요청을 읽는다. 없으면 흐름이 잘못된 것이라 예외다.
    fun get(reviewRequestId: ReviewRequestId): ReviewRequest =
        reviewRequestRepository.findById(reviewRequestId.value).orElseThrow { IllegalStateException("심사 요청이 없다") }.toReviewRequest()

    private fun ReviewRequestEntity.toReviewRequest(): ReviewRequest = ReviewRequest(
        id = ReviewRequestId(reviewRequestId),
        projectId = ProjectId(projectId),
        contentVersion = contentVersion,
        buildId = BuildId(buildId),
        status = ReviewStatus.valueOf(status),
        createdAt = createdAt,
        decidedAt = decidedAt,
        rejectionReason = rejectionReason,
    )
}
