package com.esd.review.domain

import com.esd.review.storage.ReviewReceiptRepository
import com.esd.review.storage.ReviewRepository
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 심사 저장을 맡는다. 스냅샷을 함께 저장한다.
@Component
class ReviewAppender(
    private val reviewReceiptRepository: ReviewReceiptRepository,
    private val reviewRepository: ReviewRepository,
    private val clock: Clock,
) {
    // 그 id에 결론이 없을 때만 저장한다. 저장했으면 true, 그대로 두었으면 false다.
    //   이미 심사로 저장한 id -> 그대로 둔다. 같은 메시지가 다시 온 것이다.
    //   전에 거절한 id        -> 저장하지 않는다. studio는 그 요청을 FAILED로 끝냈다. 고친 요청은 새 id로 와야 한다(#474).
    // 접수 기록(review_receipt)에 id를 먼저 넣어 차지한 쪽만 저장한다. 같은 id의 저장과 거절이 동시에 와도 하나만 일어난다.
    // 중복은 접수 기록이 막으므로 심사는 그냥 저장한다. 접수 기록과 심사는 한 트랜잭션이라 함께 저장되거나 함께 사라진다.
    fun appendIfAbsent(request: ReviewRequest): Boolean {
        val now = Instant.now(clock)
        if (!reviewReceiptRepository.insertIfAbsent(request.reviewId, ReceiptOutcome.ACCEPTED, now)) {
            return false
        }
        reviewRepository.append(
            reviewId = request.reviewId,
            snapshot = request.snapshot,
            // DB(datetime(6))는 마이크로초까지 담는다.
            requestedAt = request.requestedAt.truncatedTo(ChronoUnit.MICROS),
            receivedAt = now,
        )
        return true
    }
}
