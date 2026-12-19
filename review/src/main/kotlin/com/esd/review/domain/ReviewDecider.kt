package com.esd.review.domain

import com.esd.review.storage.ReviewRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 심사에 판정을 남기는 일을 맡는다. 판정을 적으면 studio에 전달할 결과도 outbox에 넣는다.
// Business가 연 트랜잭션 안에서 호출한다. 판정과 outbox의 행은 함께 저장되거나 함께 사라진다.
@Component
class ReviewDecider(
    private val reviewRepository: ReviewRepository,
    private val reviewReader: ReviewReader,
    private val outboxAppender: OutboxAppender,
) {
    fun approve(rawReviewId: String, reviewerId: String) = decide(rawReviewId, ReviewStatus.APPROVED, reviewerId, null)

    fun reject(rawReviewId: String, reviewerId: String, reason: String) = decide(rawReviewId, ReviewStatus.REJECTED, reviewerId, reason)

    // 판정 전인 심사에만 판정을 적는다.
    //   없는 심사(id의 모양이 틀린 경우 포함)   -> ReviewNotFoundException
    //   이미 같은 판정이 있다                  -> 그대로 둔다. 답을 못 받아 다시 보낸 요청을 받아 준다. 처음 판정한 사람과 사유가 남는다.
    //                                            outbox에도 더 넣지 않는다. 처음 판정할 때 넣은 것이 있다.
    //   이미 다른 판정이 있다                  -> ReviewAlreadyDecidedException
    private fun decide(rawReviewId: String, status: ReviewStatus, reviewerId: String, rejectionReason: String?) {
        val reviewId = ReviewId.parse(rawReviewId) ?: throw ReviewNotFoundException()
        val decided = reviewRepository.decideIfRequested(
            id = reviewId.value,
            status = status.name,
            decidedBy = reviewerId,
            // DB(timestamptz)는 마이크로초까지 담는다.
            decidedAt = Instant.now().truncatedTo(ChronoUnit.MICROS),
            rejectionReason = rejectionReason,
        )
        if (decided == 1) {
            outboxAppender.appendReviewResult(reviewReader.get(reviewId))
            return
        }
        // 적지 못했다. 심사가 없거나 이미 판정이 있다.
        val existing = reviewRepository.findById(reviewId.value).orElseThrow { ReviewNotFoundException() }
        if (existing.status != status.name) {
            throw ReviewAlreadyDecidedException()
        }
    }
}
