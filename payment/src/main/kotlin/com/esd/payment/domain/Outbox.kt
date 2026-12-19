package com.esd.payment.domain

// outbox와 relay 자체는 library(libs/outbox, package com.esd.outbox)에 있다.
// 여기에는 payment가 무엇을 전달하는지만 둔다.

// 전달할 것의 종류.
enum class OutboxType {
    // 결제 결과(PAID, CANCELED). order가 받는다. key는 주문 id다.
    PAYMENT_RESULT,
}

// 결제 결과의 payload. order의 payment-result가 받는 본문과 같다.
fun paymentResultPayload(payment: Payment): String =
    """{"paymentId":"${payment.id.value}","outcome":"${payment.outcome().name}"}"""
