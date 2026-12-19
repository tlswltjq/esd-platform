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

    // order가 주문을 내주지 않아 끝낸다. 주문이 이 결제의 몫으로 잡히지 않았으니 알릴 것이 없다. 전달한 것으로 적는다.
    fun cancelRefused(paymentId: PaymentId): Payment {
        val payment = locked(paymentId)
        payment.status = PaymentStatus.CANCELED.name
        payment.resultSent = true
        return payment.toPayment()
    }

    // 잔액이 부족해 끝낸다. 주문은 이 결제의 몫으로 잡혀 있다. 취소를 order에 전달해야 다시 결제할 수 있다.
    fun cancelInsufficient(paymentId: PaymentId, admission: OrderAdmission): Payment {
        val payment = locked(paymentId)
        payment.amount = admission.amount
        payment.currency = admission.currency
        payment.status = PaymentStatus.CANCELED.name
        payment.resultSent = false
        return payment.toPayment()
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
