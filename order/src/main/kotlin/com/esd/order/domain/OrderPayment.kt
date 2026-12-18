package com.esd.order.domain

import java.time.Instant

// payment가 알리는 결제 결과.
//   PAID      결제됐다.
//   FAILED    결제가 거절됐다. 주문은 끝난다.
//   CANCELED  결제하지 못했고 다시 결제할 수 있다(잔액 부족). 주문은 PENDING으로 돌아간다.
enum class PaymentOutcome {
    PAID,
    FAILED,
    CANCELED,
}

// 검증을 거친 결제 승인 요청(OrderPaymentValidator).
data class PaymentAdmissionRequest(
    val orderId: OrderId,
    val buyerId: AccountId,
    val paymentId: PaymentId,
)

// 검증을 거친 결제 결과(OrderPaymentValidator).
data class PaymentResultRequest(
    val orderId: OrderId,
    val paymentId: PaymentId,
    val outcome: PaymentOutcome,
)

// 결제를 시작해도 된다는 order의 응답. 금액과 통화는 주문에 저장된 값이다.
data class PaymentAdmission(
    val orderId: OrderId,
    val paymentId: PaymentId,
    val amount: Long,
    val currency: String,
    val expiresAt: Instant,
)
