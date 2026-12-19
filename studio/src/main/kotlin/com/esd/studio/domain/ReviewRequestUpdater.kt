package com.esd.studio.domain

import com.esd.outbox.OutboxListener
import com.esd.outbox.OutboxMessage
import com.esd.studio.storage.ReviewRequestRepository
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 심사 요청에 결과를 적는 일을 맡는다.
// outbox library의 OutboxListener도 구현한다. review가 심사 요청을 거절하면 그 요청을 FAILED로 끝낸다.
@Component
class ReviewRequestUpdater(
    private val reviewRequestRepository: ReviewRequestRepository,
) : OutboxListener {
    // review가 심사 요청을 4xx로 거절했다. 다시 전달하지 않으므로 요청을 FAILED로 끝낸다.
    // outbox 행에 실패를 적는 것과 같은 트랜잭션 안에서 호출된다.
    // FAILED는 진행 중이 아니라서, 창작자는 같은 내용으로도 다시 심사를 요청할 수 있다(새 id).
    override fun rejected(message: OutboxMessage, status: Int) {
        if (message.type != OutboxType.REVIEW_REQUEST.name) {
            return
        }
        reviewRequestRepository.failIfRequested(reviewRequestIdOf(message.payload).value)
    }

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
