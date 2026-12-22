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
    // 이 결제가 대신하는 앞 결제들. 그 계정이 그 주문에 만든 취소된 결제 전부다(#517). 없으면 빈 목록이다.
    // 주문이 아직 그 가운데 하나의 몫으로 잡혀 있으면(취소의 반영이 늦었다) 이 결제로 바꿔 잡는다.
    val replaces: List<PaymentId>,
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

// 주문의 지금 상태와 그 주문을 잡은 결제. 결제 중이거나 결제가 끝난 주문에만 paymentId가 있다.
data class OrderPaymentState(
    val status: OrderStatus,
    val paymentId: PaymentId?,
)
