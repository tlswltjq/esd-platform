package com.esd.review.domain

import java.time.Instant

// 심사 하나. studio의 심사 요청 하나에 대응한다.
data class Review(
    val id: ReviewId,
    // studio의 프로젝트 id와 그 요청 시점의 버전. review는 프로젝트를 갖지 않고 값으로만 안다.
    val projectId: String,
    val contentVersion: Long,
    val status: ReviewStatus,
    // studio가 요청을 저장한 시각.
    val requestedAt: Instant,
    // review가 받아 저장한 시각.
    val receivedAt: Instant,
)

// 지금은 REQUESTED뿐이다. 승인과 반려는 판정 기능과 함께 더한다.
enum class ReviewStatus {
    REQUESTED,
}

// 심사 요청을 받은 결과. 이미 받은 요청이라 그대로 두었으면 created가 false다.
data class ReceivedReview(
    val review: Review,
    val created: Boolean,
)

// 심사 요청의 id 모양이나 값이 맞지 않는다. 입력값은 담지 않는다.
class InvalidReviewRequestException : RuntimeException("INVALID_REVIEW_REQUEST")
