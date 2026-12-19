package com.esd.review.domain

import com.esd.review.storage.ReviewRepository
import org.springframework.stereotype.Component

// Implement 레이어. 심사 조회를 맡는다.
@Component
class ReviewReader(
    private val reviewRepository: ReviewRepository,
) {
    // 방금 저장했거나 이미 있다고 확인한 심사를 읽는다. 없으면 흐름이 잘못된 것이라 예외다.
    fun get(reviewId: ReviewId): Review = reviewRepository.find(reviewId) ?: throw IllegalStateException("심사가 없다")

    // 심사자가 고른 심사를 스냅샷과 함께 읽는다. 없으면(id의 모양이 틀린 경우 포함) ReviewNotFoundException이다.
    fun getDetail(rawReviewId: String): ReviewDetail {
        val reviewId = ReviewId.parse(rawReviewId) ?: throw ReviewNotFoundException()
        return reviewRepository.findDetail(reviewId) ?: throw ReviewNotFoundException()
    }

    // 판정을 기다리는 심사를 먼저 요청한 것부터 한 쪽 읽는다. 목록의 심사에는 스냅샷과 판정이 없다.
    fun findPendingPage(query: PageQuery): ReviewPage = reviewRepository.findPage(ReviewStatus.REQUESTED, query)
}
