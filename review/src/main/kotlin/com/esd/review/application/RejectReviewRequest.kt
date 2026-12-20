package com.esd.review.application

import com.esd.review.domain.ReviewRequestRejector
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 받을 수 없는 심사 요청을 거절한다(reject = 거절하다). 거절은 outbox를 거쳐 Kafka에 발행된다(topic review.review-request-rejected).
// 심사자가 심사를 반려하는 RejectReview와 다르다. 이쪽은 심사로 저장하지도 못한 요청을 studio에 되돌려 알리는 일이다.
@Service
class RejectReviewRequest(
    private val reviewRequestRejector: ReviewRequestRejector,
) {
    // 거절을 outbox에 넣었으면 true다. 알릴 대상을 알 수 없거나(심사 요청 id가 아님) 이미 심사로 저장된 요청이면 넣지 않고 false다.
    @Transactional
    fun execute(rawReviewRequestId: String): Boolean = reviewRequestRejector.reject(rawReviewRequestId)
}
