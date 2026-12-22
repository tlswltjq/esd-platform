package com.esd.studio.domain

import com.esd.studio.storage.ReviewRequestRepository
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 심사 요청의 상태를 바꾸는 일을 맡는다.
@Component
class ReviewRequestCloser(
    private val reviewRequestRepository: ReviewRequestRepository,
) {
    // review가 심사 요청을 거절했다. 요청을 FAILED로 끝낸다. REQUESTED인 요청만 바꾼다. 바꿨으면 true다.
    // 심사 요청 id가 아닌 값, 없는 요청, 이미 끝난 요청이면 그대로 두고 false다. 같은 거절이 두 번 와도 된다.
    // FAILED는 진행 중이 아니라서, 창작자는 같은 내용으로도 다시 심사를 요청할 수 있다(새 id).
    fun fail(rawReviewRequestId: String): Boolean {
        val reviewRequestId = ReviewRequestId.parse(rawReviewRequestId) ?: return false
        return reviewRequestRepository.failIfRequested(reviewRequestId)
    }

    // 결과를 기다리는(REQUESTED) 요청에만 결과를 적는다. 적었으면 true다.
    //   없는 요청                -> ReviewRequestNotFoundException
    //   이미 같은 결과가 있다     -> 그대로 두고 false. 같은 메시지가 두 번 온 경우를 받아 준다(at-least-once).
    //   이미 다른 결과가 있다     -> ReviewAlreadyDecidedException
    fun applyResult(result: ReviewResult): Boolean {
        // DB(datetime(6))는 마이크로초까지 담는다.
        if (reviewRequestRepository.applyResultIfRequested(result.copy(decidedAt = result.decidedAt.truncatedTo(ChronoUnit.MICROS)))) {
            return true
        }
        val existing = reviewRequestRepository.find(result.reviewRequestId) ?: throw ReviewRequestNotFoundException()
        if (existing.status != result.status) {
            throw ReviewAlreadyDecidedException()
        }
        return false
    }
}
