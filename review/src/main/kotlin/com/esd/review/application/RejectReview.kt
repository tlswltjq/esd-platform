package com.esd.review.application

import com.esd.review.domain.OutboxAppender
import com.esd.review.domain.OutboxDeliverer
import com.esd.review.domain.RejectionReasonValidator
import com.esd.review.domain.ReviewDecider
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewReader
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

// Business 레이어. 심사자가 사유를 적어 심사를 반려하고, studio에 전달할 결과를 outbox에 남긴다.
@Service
class RejectReview(
    private val rejectionReasonValidator: RejectionReasonValidator,
    private val reviewDecider: ReviewDecider,
    private val reviewReader: ReviewReader,
    private val outboxAppender: OutboxAppender,
    private val outboxDeliverer: OutboxDeliverer,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 흐름은 ApproveReview와 같다. 판정과 outbox를 한 트랜잭션에 저장하고, 커밋한 뒤 한 번 바로 전달해 본다.
    fun execute(reviewerId: String, rawReviewId: String, rawReason: String?): ReviewDetail {
        val reason = rejectionReasonValidator.validate(rawReason)

        // DB(timestamptz)는 마이크로초까지 담는다.
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        var decided = false
        val detail = transactionTemplate.execute {
            decided = reviewDecider.reject(rawReviewId, reviewerId, reason)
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
