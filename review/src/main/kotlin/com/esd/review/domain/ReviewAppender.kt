package com.esd.review.domain

import com.esd.review.storage.ReviewRepository
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 심사 저장을 맡는다. 스냅샷을 함께 저장한다.
@Component
class ReviewAppender(
    private val reviewRepository: ReviewRepository,
    private val clock: Clock,
) {
    // 그 id의 심사가 없을 때만 저장한다. 저장했으면 true, 이미 있어서 두었으면 false다.
    // 같은 요청이 동시에 와도 하나만 들어간다.
    fun appendIfAbsent(reviewId: ReviewId, requestedAt: Instant, snapshot: ReviewSnapshot): Boolean = reviewRepository.insertIfAbsent(
        reviewId = reviewId,
        snapshot = snapshot,
        // DB(timestamptz)는 마이크로초까지 담는다.
        requestedAt = requestedAt.truncatedTo(ChronoUnit.MICROS),
        receivedAt = Instant.now(clock),
    )
}
