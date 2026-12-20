package com.esd.review.domain

import com.esd.review.storage.ReviewRepository
import java.time.Clock
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

// Implement 레이어. 받을 수 없는 심사 요청을 거절한다(Rejector = 거절하는 것). 거절할 수 있는지 보고 outbox에 넣는다.
@Component
class ReviewRequestRejector(
    private val reviewRepository: ReviewRepository,
    private val outboxAppender: OutboxAppender,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 거절을 outbox에 넣었으면 true다. 어느 쪽이든 error 로그를 남긴다. 본문은 남기지 않는다.
    //   심사 요청 id가 없거나 id가 아닌 값 -> 알릴 대상을 알 수 없다. 넣지 않는다.
    //   이미 심사로 저장된 요청            -> 넣지 않는다. 처음 받은 것이 유효하다. 거절하면 studio는 FAILED인데 review에는 심사가 남는다.
    fun reject(rawReviewRequestId: String?): Boolean {
        val reviewId = rawReviewRequestId?.let { ReviewId.parse(it) }
        if (reviewId == null) {
            log.error("받을 수 없는 심사 요청을 넘긴다. 심사 요청 id를 읽을 수 없어 거절을 알릴 대상이 없다")
            return false
        }
        if (reviewRepository.find(reviewId) != null) {
            log.error("받을 수 없는 심사 요청을 넘긴다. 이미 심사로 저장된 요청이라 거절하지 않는다. review={}", reviewId.value)
            return false
        }
        outboxAppender.appendReviewRequestRejected(reviewId, Instant.now(clock))
        log.error("받을 수 없는 심사 요청을 거절한다. review={}", reviewId.value)
        return true
    }
}
