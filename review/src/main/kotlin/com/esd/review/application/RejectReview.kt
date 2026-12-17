package com.esd.review.application

import com.esd.review.domain.RejectionReasonValidator
import com.esd.review.domain.ReviewDecider
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewReader
import com.esd.review.domain.ReviewResultSender
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 심사자가 사유를 적어 심사를 반려하고, 그 결과를 studio에 알린다.
@Service
class RejectReview(
    private val rejectionReasonValidator: RejectionReasonValidator,
    private val reviewDecider: ReviewDecider,
    private val reviewReader: ReviewReader,
    private val reviewResultSender: ReviewResultSender,
) {
    // 판정을 적고 같은 트랜잭션 안에서 studio에 알린다. 남는 틈은 ApproveReview에 적은 것과 같다.
    @Transactional
    fun execute(reviewerId: String, rawReviewId: String, rawReason: String?): ReviewDetail {
        val reason = rejectionReasonValidator.validate(rawReason)

        val decided = reviewDecider.reject(rawReviewId, reviewerId, reason)

        val detail = reviewReader.getDetail(rawReviewId)
        if (decided) {
            reviewResultSender.send(detail.review)
        }
        return detail
    }
}
