package com.esd.payment.domain

// outbox와 relay 자체는 library(libs/outbox, package com.esd.outbox)에 있다.
// 여기에는 payment가 무엇을 전달하는지만 둔다.

// 전달할 것의 종류.
enum class OutboxType {
    // 결제 결과(PAID, CANCELED). Kafka topic payment.payment-result에 발행한다. key는 주문 id다. 지금은 order가 읽는다.
    PAYMENT_RESULT,
}

// 결제 결과의 payload. topic에 이 본문 그대로 들어간다. 읽는 쪽이 key 없이도 알 수 있게 주문 id를 함께 싣는다.
// id는 접두어 + 16진수라 따옴표나 역슬래시가 들어가지 않는다.
fun paymentResultPayload(payment: Payment): String =
    """{"orderId":"${payment.orderId.value}","paymentId":"${payment.id.value}","outcome":"${payment.outcome().name}"}"""
