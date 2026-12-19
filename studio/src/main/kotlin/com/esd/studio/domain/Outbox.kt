package com.esd.studio.domain

// outbox와 relay 자체는 library(libs/outbox, package com.esd.outbox)에 있다.
// 여기에는 studio가 무엇을 전달하는지만 둔다.

// 전달할 것의 종류.
enum class OutboxType {
    // 새 심사 요청과 그 스냅샷. review가 받는다. key는 프로젝트 id다.
    REVIEW_REQUEST,

    // 출시 요청. catalog가 받는다. key는 프로젝트 id다. payload에는 출시 요청 id만 있고, 스냅샷은 보낼 때 읽는다.
    RELEASE_REQUEST,
}

// 심사 요청의 payload(OutboxAppender.appendReviewRequest가 만든 것)에서 id를 읽는다. 모양이 다르면 흐름이 잘못된 것이라 예외다.
fun reviewRequestIdOf(payload: String): ReviewRequestId =
    Regex("""^\{"reviewRequestId":"(rvw_[0-9a-f]{32})",""").find(payload)?.let { ReviewRequestId(it.groupValues[1]) }
        ?: throw IllegalStateException("심사 요청의 payload가 아니다")

// 출시 요청의 payload. id는 "rel_" + 16진수라 따옴표나 역슬래시가 들어가지 않는다.
fun releaseRequestPayload(releaseRequestId: ReleaseRequestId): String = """{"releaseRequestId":"${releaseRequestId.value}"}"""

// 출시 요청의 payload에서 id를 읽는다. 모양이 다르면 흐름이 잘못된 것이라 예외다.
fun releaseRequestIdOf(payload: String): ReleaseRequestId =
    Regex("""^\{"releaseRequestId":"(rel_[0-9a-f]{32})"}$""").find(payload)?.let { ReleaseRequestId(it.groupValues[1]) }
        ?: throw IllegalStateException("출시 요청의 payload가 아니다")
