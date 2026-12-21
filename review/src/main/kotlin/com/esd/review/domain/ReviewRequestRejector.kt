package com.esd.review.domain

import com.esd.review.storage.ReviewReceiptRepository
import java.time.Clock
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

// Implement 레이어. 받을 수 없는 심사 요청을 거절한다(Rejector = 거절하는 것). 거절할 수 있는지 보고 outbox에 넣는다.
@Component
class ReviewRequestRejector(
    private val reviewReceiptRepository: ReviewReceiptRepository,
    private val outboxAppender: OutboxAppender,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 거절을 outbox에 넣었으면 true다. 어느 쪽이든 error 로그를 남긴다. 본문은 남기지 않는다.
    //   심사 요청 id가 없거나 id가 아닌 값 -> 알릴 대상을 알 수 없다. 넣지 않는다.
    //   이미 결론이 난 id                  -> 넣지 않는다. 처음 내린 결론이 유효하다(#474).
    //     심사로 저장한 id면 거절하지 않는다. 거절하면 studio는 FAILED인데 review에는 심사가 남는다.
    //     전에 거절한 id면 거절을 다시 발행하지 않는다. 처음 것이 outbox로 전달된다.
    // 접수 기록(review_receipt)에 id를 먼저 넣어 차지한 쪽만 거절한다. 같은 id의 저장과 거절이 동시에 와도 하나만 일어난다.
    fun reject(rawReviewRequestId: String?): Boolean {
        val reviewId = rawReviewRequestId?.let { ReviewId.parse(it) }
        if (reviewId == null) {
            log.error("받을 수 없는 심사 요청을 넘긴다. 심사 요청 id를 읽을 수 없어 거절을 알릴 대상이 없다")
            return false
        }
        val now = Instant.now(clock)
        if (!reviewReceiptRepository.insertIfAbsent(reviewId, ReceiptOutcome.REJECTED, now)) {
            log.error("받을 수 없는 심사 요청을 넘긴다. 이미 저장했거나 거절한 id라 다시 거절하지 않는다. review={}", reviewId.value)
            return false
        }
        outboxAppender.appendReviewRequestRejected(reviewId, now)
        log.error("받을 수 없는 심사 요청을 거절한다. review={}", reviewId.value)
        return true
    }
}
