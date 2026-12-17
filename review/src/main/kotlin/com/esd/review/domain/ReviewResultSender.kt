package com.esd.review.domain

import com.esd.review.storage.StudioCallFailedException
import com.esd.review.storage.StudioClient
import org.springframework.stereotype.Component

// Implement 레이어. 방금 남긴 판정을 studio에 알린다.
@Component
class ReviewResultSender(
    private val studioClient: StudioClient,
) {
    // 판정이 있는 심사만 알린다. studio가 받지 못하면 StudioUnavailableException을 던진다.
    fun send(review: Review) {
        val decision = review.decision ?: throw IllegalStateException("판정이 없는 심사는 알리지 않는다")
        try {
            studioClient.sendReviewResult(review.id.value, review.status.name, decision.decidedAt, decision.rejectionReason)
        } catch (e: StudioCallFailedException) {
            throw StudioUnavailableException(e)
        }
    }
}
