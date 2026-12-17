package com.esd.review.application

import com.esd.review.domain.ReviewDecider
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewReader
import com.esd.review.domain.ReviewResultSender
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 심사자가 심사를 승인하고, 그 결과를 studio에 알린다.
@Service
class ApproveReview(
    private val reviewDecider: ReviewDecider,
    private val reviewReader: ReviewReader,
    private val reviewResultSender: ReviewResultSender,
) {
    // 판정을 적고, 같은 트랜잭션 안에서 studio에 알린다. studio가 받지 못하면 예외가 나가 판정이 되돌려진다.
    // 그래서 "review에는 판정이 있는데 studio는 모르는 심사"는 생기지 않는다.
    // 반대의 틈은 남는다. studio는 받았는데 그 뒤 review의 커밋이 실패하면 studio에만 결과가 있다.
    // 같은 판정을 다시 보내면 studio가 같은 결과로 받아 주어 맞춰지지만, 다른 판정으로 바꿔 보내면 studio가 거절한다.
    // 또 studio의 답을 기다리는 동안(최대 5초) 이 심사의 행 잠금과 DB 연결을 쥐고 있다.
    // 둘 다 10단계에서 "저장과 알림을 나누는 방법(Outbox)"으로 푼다.
    //
    // 이미 같은 판정이 있어 그대로 둔 경우에는 다시 알리지 않는다. 저장된 판정은 studio가 받은 것뿐이기 때문이다.
    @Transactional
    fun execute(reviewerId: String, rawReviewId: String): ReviewDetail {
        val decided = reviewDecider.approve(rawReviewId, reviewerId)

        val detail = reviewReader.getDetail(rawReviewId)
        if (decided) {
            reviewResultSender.send(detail.review)
        }
        return detail
    }
}
