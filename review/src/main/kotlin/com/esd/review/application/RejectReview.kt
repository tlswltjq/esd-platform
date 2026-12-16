package com.esd.review.application

import com.esd.review.domain.RejectionReasonValidator
import com.esd.review.domain.ReviewDecider
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewReader
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 심사자가 사유를 적어 심사를 반려한다. 지금은 review 안에만 남긴다. studio에 알리는 일은 아직 없다.
@Service
class RejectReview(
    private val rejectionReasonValidator: RejectionReasonValidator,
    private val reviewDecider: ReviewDecider,
    private val reviewReader: ReviewReader,
) {
    @Transactional
    fun execute(reviewerId: String, rawReviewId: String, rawReason: String?): ReviewDetail {
        val reason = rejectionReasonValidator.validate(rawReason)

        reviewDecider.reject(rawReviewId, reviewerId, reason)

        return reviewReader.getDetail(rawReviewId)
    }
}
