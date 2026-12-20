package com.esd.review.application

import com.esd.review.domain.OutboxAppender
import com.esd.review.domain.RejectionReasonValidator
import com.esd.review.domain.ReviewDecider
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewReader
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 심사자가 사유를 적어 심사를 반려한다. 결과는 outbox를 거쳐 Kafka에 발행된다(topic review.review-decided).
@Service
class RejectReview(
    private val rejectionReasonValidator: RejectionReasonValidator,
    private val reviewDecider: ReviewDecider,
    private val outboxAppender: OutboxAppender,
    private val reviewReader: ReviewReader,
) {
    // 흐름은 ApproveReview와 같다. 판정과 outbox를 한 트랜잭션에 저장하고, 전달은 commit 뒤 outbox library와 relay가 한다.
    @Transactional
    fun execute(reviewerId: String, rawReviewId: String, rawReason: String?): ReviewDetail {
        val reason = rejectionReasonValidator.validate(rawReason)
        reviewDecider.reject(rawReviewId, reviewerId, reason)?.let { outboxAppender.appendReviewResult(it) }
        return reviewReader.getDetail(rawReviewId)
    }
}
