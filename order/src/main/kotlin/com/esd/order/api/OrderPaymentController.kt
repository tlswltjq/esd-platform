package com.esd.order.api

import com.esd.order.application.AdmitOrderPayment
import com.esd.order.domain.PaymentAdmission
import java.time.Instant
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. payment 서비스만 호출하는 내부 API다(SecurityConfiguration). gateway는 /internal/ 경로를 넘기지 않는다.
// 같은 요청을 다시 받으면 같은 응답을 한다(paymentId에 멱등).
// 결제 결과는 이 API로 받지 않는다. Kafka로 받는다(PaymentResultConsumer).
@RestController
class OrderPaymentController(
    private val admitOrderPayment: AdmitOrderPayment,
) {
    // 결제 전. 그 구매자의 PENDING이고 만료 전인 주문이면 PAYMENT_PROCESSING으로 바꾸고 결제할 금액을 응답한다.
    // 취소된 앞 결제들(replaces) 가운데 하나의 몫으로 아직 잡혀 있는 주문이면 이 결제로 바꿔 잡는다.
    @PostMapping("/internal/orders/{orderId}/payment-admission")
    fun admit(@PathVariable orderId: String, @RequestBody request: PaymentAdmissionBody): PaymentAdmissionResponse =
        PaymentAdmissionResponse.from(admitOrderPayment.execute(orderId, request.buyerId, request.paymentId, request.replaces))
}

// 값이 빠진 요청을 ORDER-013으로 응답하려고 모두 nullable로 받는다. 규칙은 OrderPaymentValidator에 있다.
class PaymentAdmissionBody(
    val paymentId: String?,
    // 결제를 요청한 계정. 주문의 구매자와 다르면 없는 주문과 같다.
    val buyerId: String?,
    // 이 결제가 대신하는 취소된 앞 결제의 id들. 없으면 보내지 않거나 빈 배열이다.
    val replaces: List<String?>? = null,
)

data class PaymentAdmissionResponse(
    val orderId: String,
    val paymentId: String,
    val amount: Long,
    val currency: String,
    val expiresAt: Instant,
) {
    companion object {
        fun from(admission: PaymentAdmission): PaymentAdmissionResponse = PaymentAdmissionResponse(
            orderId = admission.orderId.value,
            paymentId = admission.paymentId.value,
            amount = admission.amount,
            currency = admission.currency,
            expiresAt = admission.expiresAt,
        )
    }
}
