package com.esd.catalog.domain

// outbox와 relay 자체는 library(libs/outbox, package com.esd.outbox)에 있다.
// 여기에는 catalog가 무엇을 발행하는지만 둔다.

// 발행할 것의 종류.
enum class OutboxType {
    // 출시를 받아 상품에 반영했다. topic catalog.release-completed에 발행한다. key는 출시 요청 id다.
    RELEASE_COMPLETED,

    // 받을 수 없는 출시 요청의 거절. topic catalog.release-rejected에 발행한다. key는 출시 요청 id다.
    RELEASE_REJECTED,
}

// 출시 요청을 거절한 이유. 이름 그대로 거절 이벤트의 reason에 싣는다.
enum class ReleaseRejection {
    // 값이 빠졌거나 id, 값이 규칙에 맞지 않는다.
    INVALID_RELEASE,

    // 같은 상품 코드를 다른 프로젝트가 이미 출시했다.
    PRODUCT_CODE_TAKEN,
}
