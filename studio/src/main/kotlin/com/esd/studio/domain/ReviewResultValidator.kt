package com.esd.studio.domain

import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. review가 알린 심사 결과가 받을 수 있는 값인지 본다. DB를 쓰지 않는다.
@Component
class ReviewResultValidator {
    // id의 모양이 틀리면 없는 요청과 같게 본다(ReviewRequestNotFoundException). 나머지는 InvalidReviewResultException이다.
    fun validate(rawReviewRequestId: String, rawStatus: String, decidedAt: Instant, rawRejectionReason: String?): ReviewResult {
        val reviewRequestId = ReviewRequestId.parse(rawReviewRequestId) ?: throw ReviewRequestNotFoundException()
        // 결과는 승인과 반려뿐이다. REQUESTED로 되돌리는 결과는 없다.
        val status = when (rawStatus) {
            ReviewStatus.APPROVED.name -> ReviewStatus.APPROVED
            ReviewStatus.REJECTED.name -> ReviewStatus.REJECTED
            else -> throw InvalidReviewResultException()
        }
        // 사유는 반려에만 있고, 반려에는 반드시 있다. review가 확인한 규칙과 같다.
        val reason = rawRejectionReason?.trim()?.takeIf { it.isNotEmpty() }
        val valid = when (status) {
            ReviewStatus.REJECTED -> reason != null && reason.length <= MAX_REASON_LENGTH
            else -> rawRejectionReason == null
        }
        if (!valid) {
            throw InvalidReviewResultException()
        }
        return ReviewResult(reviewRequestId, status, decidedAt, reason)
    }

    companion object {
        // review_request.rejection_reason 컬럼의 길이와 같다.
        const val MAX_REASON_LENGTH = 2000
    }
}
