package com.esd.payment.domain

import com.esd.payment.storage.PaymentRepository
import org.springframework.stereotype.Component

// Implement 레이어. 결제 조회를 맡는다.
@Component
class PaymentReader(
    private val paymentRepository: PaymentRepository,
) {
    // 그 계정의 결제. 없는 결제, 남의 결제, id 형식 오류를 구분하지 않는다.
    fun get(accountId: AccountId, rawPaymentId: String): Payment {
        val paymentId = PaymentId.parse(rawPaymentId) ?: throw PaymentNotFoundException()
        return paymentRepository.findByIdAndAccountId(paymentId, accountId) ?: throw PaymentNotFoundException()
    }
}
