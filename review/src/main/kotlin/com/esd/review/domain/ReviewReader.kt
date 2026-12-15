package com.esd.review.domain

import com.esd.review.storage.ReviewRepository
import org.springframework.stereotype.Component

// Implement 레이어. 심사 조회를 맡는다.
@Component
class ReviewReader(
    private val reviewRepository: ReviewRepository,
) {
    // 방금 저장했거나 이미 있다고 확인한 심사를 읽는다. 없으면 흐름이 잘못된 것이라 예외다.
    fun get(reviewId: ReviewId): Review {
        val entity = reviewRepository.findById(reviewId.value).orElseThrow { IllegalStateException("심사가 없다") }
        return Review(
            id = ReviewId(entity.reviewId),
            projectId = entity.projectId,
            contentVersion = entity.contentVersion,
            status = ReviewStatus.valueOf(entity.status),
            requestedAt = entity.requestedAt,
            receivedAt = entity.receivedAt,
        )
    }
}
