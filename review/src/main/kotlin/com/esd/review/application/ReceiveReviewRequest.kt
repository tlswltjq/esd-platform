package com.esd.review.application

import com.esd.review.domain.ReviewAppender
import com.esd.review.domain.ReviewRequestRejector
import com.esd.review.domain.ReviewRequestValidator
import com.esd.review.domain.ReviewSnapshot
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. studio가 발행한 심사 요청을 받는다. ReviewRequestConsumer가 호출한다.
// 받을 수 있는 요청이면 심사로 저장하고, 받을 수 없는 요청이면 거절을 발행한다(outbox를 거쳐 topic review.review-request-rejected).
// HTTP일 때는 받을 수 없는 요청에 4xx로 답했다. Kafka에는 응답이 없어서 거절이 이벤트로 되돌아간다.
@Service
class ReceiveReviewRequest(
    private val reviewRequestValidator: ReviewRequestValidator,
    private val reviewRequestRejector: ReviewRequestRejector,
    private val reviewAppender: ReviewAppender,
) {
    // 심사 요청 id마다 결론은 하나다. 처음에 저장했으면 저장, 처음에 거절했으면 거절로 남는다(#474).
    // 같은 id를 다시 받으면 내용이 처음과 달라도 처음 결론을 그대로 둔다. 같은 메시지가 두 번 온 경우를 받아 준다(at-least-once).
    // 빠진 값은 null로 들어온다. 저장과 거절 가운데 하나만 일어나고, 거절은 outbox에 넣는 것이라 한 트랜잭션이다.
    @Transactional
    fun execute(rawReviewRequestId: String?, rawRequestedAt: String?, snapshot: ReviewSnapshot?) {
        val request = reviewRequestValidator.validate(rawReviewRequestId, rawRequestedAt, snapshot)
        if (request == null) {
            reviewRequestRejector.reject(rawReviewRequestId)
            return
        }

        reviewAppender.appendIfAbsent(request)
    }
}
