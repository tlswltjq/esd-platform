package com.esd.review.api

import com.esd.review.application.ApproveReview
import com.esd.review.application.GetReview
import com.esd.review.application.ListPendingReviews
import com.esd.review.application.RejectReview
import com.esd.review.domain.Review
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewPage
import com.esd.review.domain.ReviewSnapshot
import java.time.Instant
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 심사자가 쓰는 경로다. 게이트웨이가 넘긴 요청만 온다.
// 심사자만 쓸 수 있다는 규칙은 여기에 적지 않는다. SecurityConfiguration에 경로별로 모여 있다.
@RestController
class ReviewController(
    private val listPendingReviews: ListPendingReviews,
    private val getReview: GetReview,
    private val approveReview: ApproveReview,
    private val rejectReview: RejectReview,
) {
    // 판정을 기다리는 심사의 목록. 먼저 요청한 것부터다.
    @GetMapping("/reviews")
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ReviewListResponse = ReviewListResponse.from(listPendingReviews.execute(page, size))

    @GetMapping("/reviews/{reviewId}")
    fun get(@PathVariable reviewId: String): ReviewDetailResponse = ReviewDetailResponse.from(getReview.execute(reviewId))

    // 승인. 본문을 받지 않는다. 이미 승인된 심사면 그대로 200으로 답한다.
    @PostMapping("/reviews/{reviewId}/approval")
    fun approve(
        @AuthenticationPrincipal reviewer: AccountCaller,
        @PathVariable reviewId: String,
    ): ReviewDetailResponse = ReviewDetailResponse.from(approveReview.execute(reviewer.accountId, reviewId))

    // 반려. 사유가 있어야 한다. 이미 반려된 심사면 처음 사유를 그대로 둔 채 200으로 답한다.
    @PostMapping("/reviews/{reviewId}/rejection")
    fun reject(
        @AuthenticationPrincipal reviewer: AccountCaller,
        @PathVariable reviewId: String,
        @RequestBody request: RejectReviewRequest,
    ): ReviewDetailResponse = ReviewDetailResponse.from(rejectReview.execute(reviewer.accountId, reviewId, request.reason))
}

// 길이와 빈 값은 RejectionReasonValidator가 본다. 여기서 null을 받아야 빠진 사유도 같은 오류 코드로 답한다.
class RejectReviewRequest(
    val reason: String?,
)

data class ReviewListResponse(
    val items: List<ReviewSummaryResponse>,
    val page: Int,
    val size: Int,
    // 판정을 기다리는 심사의 전체 수.
    val total: Long,
) {
    companion object {
        fun from(page: ReviewPage): ReviewListResponse =
            ReviewListResponse(page.items.map { ReviewSummaryResponse.from(it) }, page.page, page.size, page.total)
    }
}

data class ReviewSummaryResponse(
    val id: String,
    val projectId: String,
    val productCode: String,
    val title: String,
    val contentVersion: Long,
    val status: String,
    val requestedAt: Instant,
) {
    companion object {
        fun from(review: Review): ReviewSummaryResponse = ReviewSummaryResponse(
            id = review.id.value,
            projectId = review.projectId,
            productCode = review.productCode,
            title = review.title,
            contentVersion = review.contentVersion,
            status = review.status.name,
            requestedAt = review.requestedAt,
        )
    }
}

data class ReviewDetailResponse(
    val id: String,
    val projectId: String,
    val productCode: String,
    val title: String,
    val contentVersion: Long,
    val status: String,
    val requestedAt: Instant,
    val receivedAt: Instant,
    // 아래 셋은 판정 전(REQUESTED)에는 null이다. rejectionReason은 반려에만 있다.
    val decidedBy: String?,
    val decidedAt: Instant?,
    val rejectionReason: String?,
    // 요청 시점의 프로젝트 내용. 그 뒤에 창작자가 프로젝트를 고쳐도 바뀌지 않는다.
    val snapshot: ReviewSnapshot,
) {
    companion object {
        fun from(detail: ReviewDetail): ReviewDetailResponse = ReviewDetailResponse(
            id = detail.review.id.value,
            projectId = detail.review.projectId,
            productCode = detail.review.productCode,
            title = detail.review.title,
            contentVersion = detail.review.contentVersion,
            status = detail.review.status.name,
            requestedAt = detail.review.requestedAt,
            receivedAt = detail.review.receivedAt,
            decidedBy = detail.review.decision?.decidedBy,
            decidedAt = detail.review.decision?.decidedAt,
            rejectionReason = detail.review.decision?.rejectionReason,
            snapshot = detail.snapshot,
        )
    }
}
