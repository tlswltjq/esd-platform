package com.esd.review.domain

import com.esd.review.storage.ReviewRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 심사에 판정을 남기는 일을 맡는다.
@Component
class ReviewDecider(
    private val reviewRepository: ReviewRepository,
    private val reviewReader: ReviewReader,
) {
    // 둘 다, 이번에 판정을 적었으면 판정이 적힌 심사를 돌려준다. 이미 같은 판정이 있어 그대로 두었으면 null이다.
    fun approve(rawReviewId: String, reviewerId: String): Review? = decide(rawReviewId, ReviewStatus.APPROVED, reviewerId, null)

    fun reject(rawReviewId: String, reviewerId: String, reason: String): Review? = decide(rawReviewId, ReviewStatus.REJECTED, reviewerId, reason)

    // 판정 전인 심사에만 판정을 적는다.
    //   없는 심사(id의 모양이 틀린 경우 포함)   -> ReviewNotFoundException
    //   이미 같은 판정이 있다                  -> 그대로 둔다. 답을 못 받아 다시 보낸 요청을 받아 준다. 처음 판정한 사람과 사유가 남는다.
    //   이미 다른 판정이 있다                  -> ReviewAlreadyDecidedException
    private fun decide(rawReviewId: String, status: ReviewStatus, reviewerId: String, rejectionReason: String?): Review? {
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
            return reviewReader.get(reviewId)
        }
        // 적지 못했다. 심사가 없거나 이미 판정이 있다.
        val existing = reviewRepository.findById(reviewId.value).orElseThrow { ReviewNotFoundException() }
        if (existing.status != status.name) {
            throw ReviewAlreadyDecidedException()
        }
        return null
    }
}
