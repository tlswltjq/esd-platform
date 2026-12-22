package com.esd.order.domain

// outbox와 relay 자체는 library(libs/outbox, package com.esd.outbox)에 있다.
// 여기에는 order가 무엇을 발행하는지만 둔다.

// 발행할 것의 종류.
enum class OutboxType {
    // 주문이 결제됐다(PAID). topic order.order-paid에 발행한다. key는 주문 id다.
    ORDER_PAID,
}
