package com.esd.review.application

import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewReader
import org.springframework.stereotype.Service

// Business 레이어. 심사 하나를 스냅샷과 함께 읽는다.
// 심사자는 누구나 모든 심사를 본다. 담당자를 나누는 일은 아직 없다.
@Service
class GetReview(
    private val reviewReader: ReviewReader,
) {
    fun execute(rawReviewId: String): ReviewDetail = reviewReader.getDetail(rawReviewId)
}
