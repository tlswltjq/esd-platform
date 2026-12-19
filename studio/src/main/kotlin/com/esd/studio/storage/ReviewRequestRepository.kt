package com.esd.studio.storage

import com.esd.studio.domain.ApprovedReview
import com.esd.studio.domain.BuildId
import com.esd.studio.domain.ProjectId
import com.esd.studio.domain.ReviewRequest
import com.esd.studio.domain.ReviewRequestId
import com.esd.studio.domain.ReviewResult
import com.esd.studio.domain.ReviewStatus
import org.springframework.stereotype.Repository

// Data Access 레이어. 심사 요청의 저장소다. table review_request를 읽고 쓴다. domain 값을 받고 돌려준다.
@Repository
class ReviewRequestRepository(
    private val reviewRequestJpaRepository: ReviewRequestJpaRepository,
) {
    // 심사 요청을 그 시점의 스냅샷(JSON)과 함께 저장한다.
    fun append(reviewRequest: ReviewRequest, snapshotJson: String) {
        reviewRequestJpaRepository.save(
            ReviewRequestEntity(
                reviewRequestId = reviewRequest.id.value,
                projectId = reviewRequest.projectId.value,
                contentVersion = reviewRequest.contentVersion,
                buildId = reviewRequest.buildId.value,
                snapshot = snapshotJson,
                status = reviewRequest.status.name,
                createdAt = reviewRequest.createdAt,
            ),
        )
    }

    fun find(reviewRequestId: ReviewRequestId): ReviewRequest? =
        reviewRequestJpaRepository.findById(reviewRequestId.value).orElse(null)?.toReviewRequest()

    // 그 프로젝트에서 그 상태인 심사 요청 하나.
    fun findFirstByStatus(projectId: ProjectId, status: ReviewStatus): ReviewRequest? =
        reviewRequestJpaRepository.findFirstByProjectIdAndStatus(projectId.value, status.name)?.toReviewRequest()

    // 가장 최근의 심사 요청. 없으면 null이다.
    fun findLatest(projectId: ProjectId): ReviewRequest? =
        reviewRequestJpaRepository.findFirstByProjectIdOrderByCreatedAtDesc(projectId.value)?.toReviewRequest()

    // 그 버전이 승인된 심사 요청과 스냅샷(JSON). 여럿이면 가장 최근 것이다. 없으면 null이다.
    fun findApproved(projectId: ProjectId, contentVersion: Long): ApprovedReview? =
        reviewRequestJpaRepository.findFirstByProjectIdAndContentVersionAndStatusOrderByCreatedAtDesc(
            projectId.value,
            contentVersion,
            ReviewStatus.APPROVED.name,
        )?.let { ApprovedReview(ReviewRequestId(it.reviewRequestId), it.snapshot) }

    // 결과를 기다리는(REQUESTED) 요청만 FAILED로 끝낸다. 바꿨으면 true다.
    fun failIfRequested(reviewRequestId: ReviewRequestId): Boolean = reviewRequestJpaRepository.failIfRequested(reviewRequestId.value) == 1

    // 결과를 기다리는(REQUESTED) 요청에만 결과를 적는다. 적었으면 true다.
    // "기다리는 중인지 보고 적는다"를 DB의 한 문장으로 해서, 같은 결과가 동시에 와도 한 번만 적힌다.
    fun applyResultIfRequested(result: ReviewResult): Boolean = reviewRequestJpaRepository.applyResultIfRequested(
        id = result.reviewRequestId.value,
        status = result.status.name,
        decidedAt = result.decidedAt,
        rejectionReason = result.rejectionReason,
    ) == 1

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
