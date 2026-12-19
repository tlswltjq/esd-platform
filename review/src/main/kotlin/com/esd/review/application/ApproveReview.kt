package com.esd.review.application

import com.esd.review.domain.OutboxAppender
import com.esd.review.domain.ReviewDecider
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewReader
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 심사자가 심사를 승인한다. 결과는 outbox를 거쳐 Kafka에 발행된다(topic review.review-decided).
@Service
class ApproveReview(
    private val reviewDecider: ReviewDecider,
    private val outboxAppender: OutboxAppender,
    private val reviewReader: ReviewReader,
) {
    // 트랜잭션 하나에서 판정을 적고 outbox에 결과를 넣는다. 둘은 함께 저장되거나 함께 사라진다.
    // 이미 같은 판정이 있어 그대로 둔 경우에는 outbox에 넣지 않는다. 처음 판정할 때 넣은 것이 있다.
    // 이 트랜잭션 안에서는 발행하지 않는다. 발행은 commit 뒤 outbox library가 한 번 바로 해 보고, 남으면 relay가 한다.
    // 응답은 전달을 기다리지 않는다. 전달에 실패해도 판정은 저장됐고 응답은 성공이다.
    @Transactional
    fun execute(reviewerId: String, rawReviewId: String): ReviewDetail {
        reviewDecider.approve(rawReviewId, reviewerId)?.let { outboxAppender.appendReviewResult(it) }
        return reviewReader.getDetail(rawReviewId)
    }
}
