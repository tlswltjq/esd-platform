package com.esd.payment.api

import com.esd.payment.application.GetMyPayment
import com.esd.payment.application.PayOrder
import com.esd.payment.domain.Payment
import java.time.Instant
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 주문 결제를 받는다. 구매자만 쓴다(SecurityConfiguration).
@RestController
class PaymentController(
    private val payOrder: PayOrder,
    private val getMyPayment: GetMyPayment,
) {
    // 주문을 재화로 결제한다. 새로 결제했으면 201, 이미 결제한 주문이면 200으로 그 결제를 응답한다.
    @PostMapping("/payments")
    fun pay(@AuthenticationPrincipal buyer: AccountCaller, @RequestBody request: PayBody): ResponseEntity<PaymentResponse> {
        val result = payOrder.execute(buyer.accountId, request.orderId)
        val status = if (result.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(PaymentResponse.from(result.payment))
    }

    @GetMapping("/payments/{paymentId}")
    fun get(@AuthenticationPrincipal buyer: AccountCaller, @PathVariable paymentId: String): PaymentResponse =
        PaymentResponse.from(getMyPayment.execute(buyer.accountId, paymentId))
}

// 값이 빠진 요청을 PAYMENT-006으로 응답하려고 nullable로 받는다.
class PayBody(
    // 결제할 주문. 멱등 키이기도 하다. 주문 하나에 결제는 하나다.
    val orderId: String?,
)

data class PaymentResponse(
    val id: String,
    val orderId: String,
    val method: String,
    val amount: Long?,
    val currency: String?,
    val status: String,
    val createdAt: Instant,
    val paidAt: Instant?,
) {
    companion object {
        fun from(payment: Payment): PaymentResponse = PaymentResponse(
            id = payment.id.value,
            orderId = payment.orderId.value,
            method = payment.method.name,
            amount = payment.amount,
            currency = payment.currency,
            status = payment.status.name,
            createdAt = payment.createdAt,
            paidAt = payment.paidAt,
        )
    }
}
