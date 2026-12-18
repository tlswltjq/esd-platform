package com.esd.payment.domain

import com.esd.payment.storage.PaymentEntity
import com.esd.payment.storage.PaymentRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 결제의 상태 변경을 맡는다.
// markResultSent 말고는 모두 Business가 연 트랜잭션 안에서, lock을 먼저 호출한 뒤에 호출한다.
@Component
class PaymentUpdater(
    private val paymentRepository: PaymentRepository,
) {
    // 결제 행을 잠그고 지금 값을 읽는다. 트랜잭션이 끝날 때까지 같은 결제의 다른 요청은 여기서 기다린다.
    fun lock(paymentId: PaymentId): Payment = locked(paymentId).toPayment()

    // 차감을 마친 결제를 PAID로 바꾼다.
    fun markPaid(paymentId: PaymentId, admission: OrderAdmission, now: Instant): Payment {
        val payment = locked(paymentId)
        payment.amount = admission.amount
        payment.currency = admission.currency
        payment.status = PaymentStatus.PAID.name
        payment.paidAt = now
        return payment.toPayment()
    }

    // 차감하지 않고 끝낸다. order에 알릴 것이 남았으면 resultSent를 false로 둔다.
    fun cancel(paymentId: PaymentId, admission: OrderAdmission?, resultSent: Boolean) {
        val payment = locked(paymentId)
        payment.amount = admission?.amount
        payment.currency = admission?.currency
        payment.status = PaymentStatus.CANCELED.name
        payment.resultSent = resultSent
    }

    // 결과를 order에 전달했다고 적는다. 트랜잭션 밖에서 호출해도 된다(저장 한 번).
    fun markResultSent(paymentId: PaymentId) {
        val payment = paymentRepository.findById(paymentId.value).orElseThrow { IllegalStateException("결제가 없다") }
        if (!payment.resultSent) {
            payment.resultSent = true
            paymentRepository.save(payment)
        }
    }

    private fun locked(paymentId: PaymentId): PaymentEntity =
        paymentRepository.findForUpdate(paymentId.value) ?: throw IllegalStateException("결제가 없다")
}
