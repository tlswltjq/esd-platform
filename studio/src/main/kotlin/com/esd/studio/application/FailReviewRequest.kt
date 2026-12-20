package com.esd.studio.application

import com.esd.studio.domain.ReviewRequestCloser
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. review가 받을 수 없다고 거절한 심사 요청을 FAILED로 끝낸다(fail = 실패로 끝내다).
// FAILED는 진행 중이 아니라서, 창작자는 같은 내용으로도 다시 심사를 요청할 수 있다(새 id).
@Service
class FailReviewRequest(
    private val reviewRequestCloser: ReviewRequestCloser,
) {
    // 바꿨으면 true다. 심사 요청 id가 아닌 값, 없는 요청, 이미 끝난 요청이면 그대로 두고 false다.
    @Transactional
    fun execute(rawReviewRequestId: String): Boolean = reviewRequestCloser.fail(rawReviewRequestId)
}
