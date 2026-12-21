package com.esd.order.domain

import org.springframework.stereotype.Component

// Implement 레이어. payment가 보낸 결제 승인 요청과 결제 결과의 입력을 본다. DB를 쓰지 않는다.
@Component
class OrderPaymentValidator {
    // 주문 id의 형식이 틀리면 없는 주문과 같다. 나머지 입력이 틀리면 InvalidPaymentRequestException이다.
    // replaces는 없어도 된다. 있는데 형식이 틀리면 InvalidPaymentRequestException이다.
    fun validateAdmission(rawOrderId: String, rawBuyerId: String?, rawPaymentId: String?, rawReplaces: String?): PaymentAdmissionRequest {
        val orderId = OrderId.parse(rawOrderId) ?: throw OrderNotFoundException()
        val buyerId = AccountId.parse(rawBuyerId) ?: throw InvalidPaymentRequestException()
        val paymentId = PaymentId.parse(rawPaymentId) ?: throw InvalidPaymentRequestException()
        val replaces = rawReplaces?.let { PaymentId.parse(it) ?: throw InvalidPaymentRequestException() }
        return PaymentAdmissionRequest(orderId, buyerId, paymentId, replaces)
    }

    fun validateResult(rawOrderId: String, rawPaymentId: String?, rawOutcome: String?): PaymentResultRequest {
        val orderId = OrderId.parse(rawOrderId) ?: throw OrderNotFoundException()
        val paymentId = PaymentId.parse(rawPaymentId) ?: throw InvalidPaymentRequestException()
        val outcome = PaymentOutcome.entries.firstOrNull { it.name == rawOutcome } ?: throw InvalidPaymentRequestException()
        return PaymentResultRequest(orderId, paymentId, outcome)
    }
}
