package com.esd.payment.domain

import org.springframework.stereotype.Component

// Implement 레이어. 결제 요청의 입력을 본다(validator = 검증하는 것). DB를 쓰지 않는다.
@Component
class PaymentRequestValidator {
    fun validate(rawOrderId: String?): OrderId = OrderId.parse(rawOrderId) ?: throw InvalidPaymentRequestException()
}
