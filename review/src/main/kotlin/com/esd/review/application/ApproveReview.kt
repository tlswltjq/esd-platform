package com.esd.review.application

import com.esd.review.domain.OutboxAppender
import com.esd.review.domain.OutboxDeliverer
import com.esd.review.domain.ReviewDecider
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewReader
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

// Business 레이어. 심사자가 심사를 승인하고, studio에 전달할 결과를 outbox에 남긴다.
@Service
class ApproveReview(
    private val reviewDecider: ReviewDecider,
    private val reviewReader: ReviewReader,
    private val outboxAppender: OutboxAppender,
    private val outboxDeliverer: OutboxDeliverer,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 1. 트랜잭션 하나에서 판정을 적고 outbox에 결과를 넣는다. 둘은 함께 저장되거나 함께 사라진다.
    //    이 트랜잭션 안에서는 studio를 호출하지 않는다. 심사 행의 잠금을 쥔 채 studio의 답을 기다리지 않는다.
    // 2. 커밋한 뒤 그 결과를 한 번 바로 전달해 본다. 실패해도 판정은 저장됐고 응답은 성공이다. 남은 것은 relay가 전달한다.
    //
    // 이미 같은 판정이 있어 그대로 둔 경우에는 outbox에 넣지 않는다. 처음 판정할 때 넣은 것이 있다.
    fun execute(reviewerId: String, rawReviewId: String): ReviewDetail {
        // DB(timestamptz)는 마이크로초까지 담는다.
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        var decided = false
        val detail = transactionTemplate.execute {
            decided = reviewDecider.approve(rawReviewId, reviewerId)
            val detail = reviewReader.getDetail(rawReviewId)
            if (decided) {
                outboxAppender.appendReviewResult(detail.review, now)
            }
            detail
        }
        if (decided) {
            try {
                transactionTemplate.execute { outboxDeliverer.deliverNextOf(detail.review.id.value, now) }
            } catch (e: RuntimeException) {
                // 전달 결과를 적지 못했다(DB 오류 등). relay가 다시 전달한다.
                log.warn("판정 결과의 즉시 전달에 실패했다. {}", e.javaClass.simpleName)
            }
        }
        return detail
    }
}
