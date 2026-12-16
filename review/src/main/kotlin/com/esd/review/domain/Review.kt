package com.esd.review.domain

import java.time.Instant

// 심사 하나. studio의 심사 요청 하나에 대응한다.
data class Review(
    val id: ReviewId,
    // studio의 프로젝트 id와 그 요청 시점의 버전. review는 프로젝트를 갖지 않고 값으로만 안다.
    val projectId: String,
    val contentVersion: Long,
    // 목록에서 무엇인지 알아보는 값. 요청 시점의 것이다.
    val productCode: String,
    val title: String,
    val status: ReviewStatus,
    // studio가 요청을 저장한 시각.
    val requestedAt: Instant,
    // review가 받아 저장한 시각.
    val receivedAt: Instant,
    // 판정. 판정 전(REQUESTED)에는 null이다.
    val decision: Decision? = null,
)

// 심사자가 남긴 판정. 한번 남기면 바뀌지 않는다.
data class Decision(
    // 판정한 심사자의 계정 id.
    val decidedBy: String,
    val decidedAt: Instant,
    // 반려한 까닭. 승인이면 null이다.
    val rejectionReason: String?,
)

// REQUESTED에서 APPROVED나 REJECTED로 한 번만 바뀐다.
enum class ReviewStatus {
    REQUESTED,
    APPROVED,
    REJECTED,
}

// 심사 요청을 받은 결과. 이미 받은 요청이라 그대로 두었으면 created가 false다.
data class ReceivedReview(
    val review: Review,
    val created: Boolean,
)

// 심사 요청의 id 모양이나 값이 맞지 않는다. 입력값은 담지 않는다.
class InvalidReviewRequestException : RuntimeException("INVALID_REVIEW_REQUEST")

// 스냅샷까지 읽은 심사 하나. 심사자가 판정할 때 보는 내용이다.
data class ReviewDetail(
    val review: Review,
    val snapshot: ReviewSnapshot,
)

// 목록의 한 쪽. total은 조건에 맞는 전체 수다.
data class ReviewPage(
    val items: List<Review>,
    val page: Int,
    val size: Int,
    val total: Long,
)

// 검증을 거친 목록 조회 조건(PageValidator).
data class PageQuery(
    val page: Int,
    val size: Int,
)

// 그 id의 심사가 없다. id의 모양이 틀린 경우도 같다.
class ReviewNotFoundException : RuntimeException("REVIEW_NOT_FOUND")

// page나 size가 범위를 벗어났다.
class InvalidPageException : RuntimeException("INVALID_PAGE")

// 이미 다른 판정이 남아 있다. 확정된 판정은 바꿀 수 없다.
class ReviewAlreadyDecidedException : RuntimeException("REVIEW_ALREADY_DECIDED")

// 반려 사유가 비었거나 너무 길다. 입력값은 담지 않는다.
class InvalidRejectionReasonException : RuntimeException("INVALID_REJECTION_REASON")

// 판정을 studio에 전하지 못했다. 판정은 저장하지 않는다.
class StudioUnavailableException(cause: Throwable) : RuntimeException("STUDIO_UNAVAILABLE", cause)
