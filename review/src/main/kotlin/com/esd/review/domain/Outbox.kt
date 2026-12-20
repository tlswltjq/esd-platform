package com.esd.review.domain

// outbox와 relay 자체는 library(libs/outbox, package com.esd.outbox)에 있다.
// 여기에는 review가 무엇을 전달하는지만 둔다.

// 전달할 것의 종류.
enum class OutboxType {
    // 심사의 판정 결과(APPROVED, REJECTED). topic review.review-decided에 발행한다. key는 심사 요청 id다.
    REVIEW_RESULT,

    // 받을 수 없는 심사 요청의 거절. topic review.review-request-rejected에 발행한다. key는 심사 요청 id다.
    REVIEW_REQUEST_REJECTED,
}
