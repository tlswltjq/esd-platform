package com.esd.studio.api

import com.esd.studio.application.ReceiveReviewResult
import java.time.Instant
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 다른 서비스가 부르는 경로(/internal/)다. 게이트웨이는 이 경로를 밖으로 넘기지 않는다.
// 누가 부를 수 있는지는 여기에 적지 않는다. SecurityConfiguration에 경로별로 모여 있다.
@RestController
class InternalReviewResultController(
    private val receiveReviewResult: ReceiveReviewResult,
) {
    // review가 심사 결과를 알린다. 처음 받았든 다시 받았든 200과 그 심사 요청을 답한다.
    @PostMapping("/internal/review-results")
    fun receive(@RequestBody request: ReceiveReviewResultBody): ReviewRequestResponse = ReviewRequestResponse.from(
        receiveReviewResult.execute(request.reviewRequestId, request.status, request.decidedAt, request.rejectionReason),
    )
}

// review가 보내는 본문. 빠진 필드가 있으면 컨트롤러에 닿기 전에 400이다.
class ReceiveReviewResultBody(
    // studio가 만든 심사 요청 id(rvw_). review의 심사 id와 같은 값이다.
    val reviewRequestId: String,
    // APPROVED 또는 REJECTED.
    val status: String,
    // 심사자가 판정한 시각.
    val decidedAt: Instant,
    // 반려에만 있다.
    val rejectionReason: String?,
)
