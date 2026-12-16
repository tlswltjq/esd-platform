package com.esd.studio.domain

import com.esd.studio.storage.ReviewRequestRepository
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 심사 요청에 결과를 적는 일을 맡는다.
@Component
class ReviewRequestUpdater(
    private val reviewRequestRepository: ReviewRequestRepository,
) {
    // 결과를 기다리는(REQUESTED) 요청에만 결과를 적는다. 적었으면 true다.
    //   없는 요청                -> ReviewRequestNotFoundException
    //   이미 같은 결과가 있다     -> 그대로 두고 false. review가 답을 못 받아 다시 알린 경우를 받아 준다.
    //   이미 다른 결과가 있다     -> ReviewAlreadyDecidedException
    fun applyResult(result: ReviewResult): Boolean {
        val applied = reviewRequestRepository.applyResultIfRequested(
            id = result.reviewRequestId.value,
            status = result.status.name,
            // DB(timestamptz)는 마이크로초까지 담는다.
            decidedAt = result.decidedAt.truncatedTo(ChronoUnit.MICROS),
            rejectionReason = result.rejectionReason,
        )
        if (applied == 1) {
            return true
        }
        val existing = reviewRequestRepository.findById(result.reviewRequestId.value).orElseThrow { ReviewRequestNotFoundException() }
        if (existing.status != result.status.name) {
            throw ReviewAlreadyDecidedException()
        }
        return false
    }
}
