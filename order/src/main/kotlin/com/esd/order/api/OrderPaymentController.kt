package com.esd.order.api

import com.esd.order.application.AdmitOrderPayment
import com.esd.order.application.ApplyPaymentResult
import com.esd.order.domain.PaymentAdmission
import java.time.Instant
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. payment 서비스만 호출하는 내부 API다(SecurityConfiguration). gateway는 /internal/ 경로를 넘기지 않는다.
// 둘 다 같은 요청을 다시 받으면 같은 응답을 한다(paymentId에 멱등).
@RestController
class OrderPaymentController(
    private val admitOrderPayment: AdmitOrderPayment,
    private val applyPaymentResult: ApplyPaymentResult,
) {
    // 결제 전. 그 구매자의 PENDING이고 만료 전인 주문이면 PAYMENT_PROCESSING으로 바꾸고 결제할 금액을 응답한다.
    @PostMapping("/internal/orders/{orderId}/payment-admission")
    fun admit(@PathVariable orderId: String, @RequestBody request: PaymentAdmissionBody): PaymentAdmissionResponse =
        PaymentAdmissionResponse.from(admitOrderPayment.execute(orderId, request.buyerId, request.paymentId))

    // 결제 후. outcome은 PAID, FAILED, CANCELED(PENDING으로 복귀)다.
    @PostMapping("/internal/orders/{orderId}/payment-result")
    fun result(@PathVariable orderId: String, @RequestBody request: PaymentResultBody): PaymentResultResponse =
        PaymentResultResponse(orderId, applyPaymentResult.execute(orderId, request.paymentId, request.outcome).name)
}

// 값이 빠진 요청을 ORDER-013으로 응답하려고 모두 nullable로 받는다. 규칙은 OrderPaymentValidator에 있다.
class PaymentAdmissionBody(
    val paymentId: String?,
    // 결제를 요청한 계정. 주문의 구매자와 다르면 없는 주문과 같다.
    val buyerId: String?,
)

class PaymentResultBody(
    val paymentId: String?,
    val outcome: String?,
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

data class PaymentResultResponse(
    val orderId: String,
    val status: String,
)
