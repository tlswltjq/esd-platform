package com.esd.review.application

import com.esd.review.domain.ReceivedReview
import com.esd.review.domain.ReviewAppender
import com.esd.review.domain.ReviewReader
import com.esd.review.domain.ReviewRequestValidator
import com.esd.review.domain.ReviewSnapshot
import java.time.Instant
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. studio가 발행한 심사 요청을 받아 심사로 저장한다. ReviewRequestConsumer가 호출한다.
@Service
class ReceiveReviewRequest(
    private val reviewRequestValidator: ReviewRequestValidator,
    private val reviewAppender: ReviewAppender,
    private val reviewReader: ReviewReader,
) {
    // 같은 요청을 다시 받아도 심사는 하나다. 같은 메시지가 두 번 온 경우를 받아 준다(at-least-once).
    // 다시 받은 요청의 내용이 처음과 달라도 처음 저장한 것을 그대로 둔다.
    @Transactional
    fun execute(rawReviewRequestId: String, requestedAt: Instant, snapshot: ReviewSnapshot): ReceivedReview {
        val reviewId = reviewRequestValidator.validate(rawReviewRequestId, snapshot)

        val created = reviewAppender.appendIfAbsent(reviewId, requestedAt, snapshot)

        return ReceivedReview(reviewReader.get(reviewId), created)
    }
}
