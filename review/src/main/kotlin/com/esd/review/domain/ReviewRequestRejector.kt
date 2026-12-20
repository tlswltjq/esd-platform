package com.esd.review.domain

import com.esd.review.storage.ReviewRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 받을 수 없는 심사 요청을 거절한다(Rejector = 거절하는 것). 거절할 수 있는지 보고 outbox에 넣는다.
@Component
class ReviewRequestRejector(
    private val reviewRepository: ReviewRepository,
    private val outboxAppender: OutboxAppender,
    private val clock: Clock,
) {
    // 거절을 outbox에 넣었으면 true다.
    //   심사 요청 id가 아닌 값     -> 알릴 대상을 알 수 없다. 넣지 않는다.
    //   이미 심사로 저장된 요청     -> 넣지 않는다. 처음 받은 것이 유효하다. 거절하면 studio는 FAILED인데 review에는 심사가 남는다.
    fun reject(rawReviewRequestId: String): Boolean {
        val reviewId = ReviewId.parse(rawReviewRequestId) ?: return false
        if (reviewRepository.find(reviewId) != null) {
            return false
        }
        outboxAppender.appendReviewRequestRejected(reviewId, Instant.now(clock))
        return true
    }
}
