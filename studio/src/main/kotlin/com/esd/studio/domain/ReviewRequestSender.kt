package com.esd.studio.domain

import com.esd.studio.storage.ReviewCallFailedException
import com.esd.studio.storage.ReviewClient
import org.springframework.stereotype.Component

// Implement 레이어. 저장한 심사 요청을 review 서비스에 넘긴다.
@Component
class ReviewRequestSender(
    private val reviewClient: ReviewClient,
) {
    // review가 받지 못하면 ReviewUnavailableException을 던진다.
    fun send(reviewRequest: ReviewRequest, snapshotJson: String) {
        try {
            reviewClient.sendReviewRequest(reviewRequest.id.value, reviewRequest.createdAt, snapshotJson)
        } catch (e: ReviewCallFailedException) {
            throw ReviewUnavailableException(e)
        }
    }
}
