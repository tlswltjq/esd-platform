package com.esd.studio.application

import com.esd.studio.domain.ReviewRequest
import com.esd.studio.domain.ReviewRequestReader
import com.esd.studio.domain.ReviewRequestCloser
import com.esd.studio.domain.ReviewResultValidator
import java.time.Instant
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. review가 발행한 심사 결과(승인, 반려)를 심사 요청에 적는다. ReviewResultConsumer가 호출한다.
// 결과가 적히면 그 요청은 더 이상 진행 중이 아니라서, 창작자는 내용을 고쳐 다시 심사를 요청할 수 있다.
@Service
class ReceiveReviewResult(
    private val reviewResultValidator: ReviewResultValidator,
    private val reviewRequestCloser: ReviewRequestCloser,
    private val reviewRequestReader: ReviewRequestReader,
) {
    // 같은 결과를 다시 받아도 처음 것을 그대로 둔다.
    @Transactional
    fun execute(rawReviewRequestId: String, rawStatus: String, decidedAt: Instant, rawRejectionReason: String?): ReviewRequest {
        val result = reviewResultValidator.validate(rawReviewRequestId, rawStatus, decidedAt, rawRejectionReason)

        reviewRequestCloser.applyResult(result)

        return reviewRequestReader.get(result.reviewRequestId)
    }
}
