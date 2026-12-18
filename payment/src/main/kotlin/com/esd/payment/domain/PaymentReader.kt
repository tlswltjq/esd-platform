package com.esd.payment.domain

import com.esd.payment.storage.PaymentEntity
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
        return paymentRepository.findByPaymentIdAndAccountId(paymentId.value, accountId.value)?.toPayment() ?: throw PaymentNotFoundException()
    }

    // 그 계정이 그 주문에 한 결제 가운데, 취소됐는데 order에 아직 전달하지 못한 것.
    fun findUnsentCanceled(orderId: OrderId, accountId: AccountId): List<Payment> =
        paymentRepository.findByOrderIdAndAccountIdAndStatusAndResultSent(
            orderId.value,
            accountId.value,
            PaymentStatus.CANCELED.name,
            false,
        ).map { it.toPayment() }
}

// PaymentAppender, PaymentUpdater도 쓴다.
internal fun PaymentEntity.toPayment(): Payment = Payment(
    id = PaymentId(paymentId),
    orderId = OrderId(orderId),
    accountId = AccountId(accountId),
    method = PaymentMethod.valueOf(method),
    amount = amount,
    currency = currency,
    status = PaymentStatus.valueOf(status),
    resultSent = resultSent,
    createdAt = createdAt,
    paidAt = paidAt,
)
