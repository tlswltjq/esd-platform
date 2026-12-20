package com.esd.studio.domain

// outbox와 relay 자체는 library(libs/outbox, package com.esd.outbox)에 있다.
// 여기에는 studio가 무엇을 전달하는지만 둔다.

// 전달할 것의 종류.
enum class OutboxType {
    // 새 심사 요청과 그 스냅샷. topic studio.review-requested에 발행한다. key는 프로젝트 id다.
    REVIEW_REQUEST,

    // 출시 요청과 승인된 스냅샷. topic studio.release-requested에 발행한다. key는 프로젝트 id다.
    RELEASE_REQUEST,
}
