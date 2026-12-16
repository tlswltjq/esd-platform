package com.esd.review.domain

import com.esd.review.storage.ReviewEntity
import com.esd.review.storage.ReviewRepository
import com.esd.review.storage.ReviewSummaryRow
import java.time.Instant
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Implement 레이어. 심사 조회를 맡는다.
@Component
class ReviewReader(
    private val reviewRepository: ReviewRepository,
    private val jsonMapper: JsonMapper,
) {
    // 방금 저장했거나 이미 있다고 확인한 심사를 읽는다. 없으면 흐름이 잘못된 것이라 예외다.
    fun get(reviewId: ReviewId): Review =
        reviewRepository.findById(reviewId.value).orElseThrow { IllegalStateException("심사가 없다") }.toReview()

    // 심사자가 고른 심사를 스냅샷과 함께 읽는다. 없으면(id의 모양이 틀린 경우 포함) ReviewNotFoundException이다.
    fun getDetail(rawReviewId: String): ReviewDetail {
        val reviewId = ReviewId.parse(rawReviewId) ?: throw ReviewNotFoundException()
        val entity = reviewRepository.findById(reviewId.value).orElseThrow { ReviewNotFoundException() }
        return ReviewDetail(entity.toReview(), jsonMapper.readValue(entity.snapshot, ReviewSnapshot::class.java))
    }

    // 판정을 기다리는 심사를 먼저 요청한 것부터 한 쪽 읽는다. 요청 시각이 같으면 id 순이라 쪽 사이에 순서가 흔들리지 않는다.
    // 스냅샷은 읽지 않는다. 본문이 커서 목록마다 싣기에는 무겁다.
    fun findPendingPage(query: PageQuery): ReviewPage {
        val sort = Sort.by(Sort.Order.asc("requestedAt"), Sort.Order.asc("reviewId"))
        val page = reviewRepository.findByStatus(ReviewStatus.REQUESTED.name, PageRequest.of(query.page, query.size, sort))
        return ReviewPage(
            items = page.content.map { it.toReview() },
            page = query.page,
            size = query.size,
            total = page.totalElements,
        )
    }

    private fun ReviewEntity.toReview(): Review = Review(
        id = ReviewId(reviewId),
        projectId = projectId,
        contentVersion = contentVersion,
        productCode = productCode,
        title = title,
        status = ReviewStatus.valueOf(status),
        requestedAt = requestedAt,
        receivedAt = receivedAt,
        decision = decision(decidedBy, decidedAt, rejectionReason),
    )

    // 목록은 판정 전인 것만 읽으므로 판정이 없다.
    private fun ReviewSummaryRow.toReview(): Review = Review(
        id = ReviewId(reviewId),
        projectId = projectId,
        contentVersion = contentVersion,
        productCode = productCode,
        title = title,
        status = ReviewStatus.valueOf(status),
        requestedAt = requestedAt,
        receivedAt = receivedAt,
    )

    // 판정 전에는 판정한 사람과 시각이 비어 있다(DB의 ck_review_decision이 함께 있거나 함께 없게 한다).
    private fun decision(decidedBy: String?, decidedAt: Instant?, rejectionReason: String?): Decision? =
        if (decidedBy != null && decidedAt != null) Decision(decidedBy, decidedAt, rejectionReason) else null
}
