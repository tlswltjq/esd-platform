package com.esd.review.api

import com.esd.review.application.ReceiveReviewRequest
import com.esd.review.domain.Review
import com.esd.review.domain.ReviewSnapshot
import java.time.Instant
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 다른 서비스가 부르는 경로(/internal/)다. 게이트웨이는 이 경로를 밖으로 넘기지 않는다.
// 누가 부를 수 있는지는 여기에 적지 않는다. SecurityConfiguration에 경로별로 모여 있다.
@RestController
class InternalReviewRequestController(
    private val receiveReviewRequest: ReceiveReviewRequest,
) {
    // studio가 심사 요청을 넘긴다. 새로 저장했으면 201, 이미 받은 요청이면 200이다. 두 경우 모두 저장된 값을 답한다.
    @PostMapping("/internal/review-requests")
    fun receive(@RequestBody request: ReceiveReviewRequestBody): ResponseEntity<ReceivedReviewResponse> {
        val received = receiveReviewRequest.execute(request.reviewRequestId, request.requestedAt, request.snapshot)
        val status = if (received.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(ReceivedReviewResponse.from(received.review))
    }
}

// studio가 보내는 본문. 빠진 필드가 있으면 컨트롤러에 닿기 전에 400이다.
class ReceiveReviewRequestBody(
    // studio가 만든 심사 요청 id(rvw_). review도 이 값을 심사의 id로 쓴다.
    val reviewRequestId: String,
    // studio가 요청을 저장한 시각.
    val requestedAt: Instant,
    val snapshot: ReviewSnapshot,
)

class ReceivedReviewResponse(
    val id: String,
    val projectId: String,
    val contentVersion: Long,
    val status: String,
    val requestedAt: Instant,
    val receivedAt: Instant,
) {
    companion object {
        fun from(review: Review): ReceivedReviewResponse = ReceivedReviewResponse(
            id = review.id.value,
            projectId = review.projectId,
            contentVersion = review.contentVersion,
            status = review.status.name,
            requestedAt = review.requestedAt,
            receivedAt = review.receivedAt,
        )
    }
}
