package com.esd.review.application

import com.esd.review.domain.ReviewDecider
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewReader
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 심사자가 심사를 승인한다. 결과는 outbox를 거쳐 studio에 전달된다.
@Service
class ApproveReview(
    private val reviewDecider: ReviewDecider,
    private val reviewReader: ReviewReader,
) {
    // 트랜잭션 하나에서 판정을 적고 outbox에 결과를 넣는다(ReviewDecider). 둘은 함께 저장되거나 함께 사라진다.
    // 이 트랜잭션 안에서는 studio를 호출하지 않는다. 전달은 commit 뒤 outbox library가 한 번 바로 해 보고, 남으면 relay가 한다.
    // 전달에 실패해도 판정은 저장됐고 응답은 성공이다.
    @Transactional
    fun execute(reviewerId: String, rawReviewId: String): ReviewDetail {
        reviewDecider.approve(rawReviewId, reviewerId)
        return reviewReader.getDetail(rawReviewId)
    }
}
