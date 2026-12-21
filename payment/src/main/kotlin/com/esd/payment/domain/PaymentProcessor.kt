package com.esd.payment.domain

import com.esd.outbox.OutboxDeliverer
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

// Implement 레이어. 만들어 둔 결제 하나를 끝까지 처리한다(processor = 처리하는 것).
// 결제 행을 잠그고, order에 admission을 요청하고, 잔액을 차감하고, 결제를 PAID나 CANCELED로 바꾼다.
// 그 결과를 outbox에 넣는 것까지 한 트랜잭션이고, 그 트랜잭션을 여기서 연다. 결제의 확정과 전달할 결과가 함께 저장되거나 함께 사라진다.
//
// order의 답을 기다리는 동안(최대 5초) 결제 행의 잠금과 DB 연결을 쥐고 있다.
// 잠금이 없으면 같은 주문의 요청 둘이 엇갈려, 취소된 결제로 주문을 다시 잡아 두는 일이 생긴다.
// 잔액 행은 order의 답을 받은 뒤에 잠그므로 그동안 충전은 막히지 않는다.
@Component
class PaymentProcessor(
    private val paymentUpdater: PaymentUpdater,
    private val walletBalanceChanger: WalletBalanceChanger,
    private val orderAdmissionRequester: OrderAdmissionRequester,
    private val outboxDeliverer: OutboxDeliverer,
    private val outboxAppender: OutboxAppender,
    private val clock: Clock,
) {
    @Transactional
    fun process(started: Payment): PayAttempt {
        val attempt = attempt(started)
        // order에 전달할 것이 없는 시도면 넣지 않는다.
        attempt.paymentToDeliver()?.let { outboxAppender.appendPaymentResult(it) }
        return attempt
    }

    private fun attempt(started: Payment): PayAttempt {
        val payment = paymentUpdater.lock(started.id)
        if (payment.isPaid()) {
            // 이미 결제한 주문이다.
            return PayAttempt.Paid(payment, created = false)
        }
        if (payment.isCanceled()) {
            return PayAttempt.CanceledMeanwhile
        }
        // 전에 취소된 결제의 CANCELED가 아직 발행되지 않았다. 주문이 그 결제의 몫으로 잡혀 있어 admission이 거절된다.
        // 거절로 처리하지 않고 502로 끝낸다. 결제는 PROCESSING으로 남고, 발행된 뒤 같은 요청을 다시 보내면 이어서 한다.
        // 발행됐어도 order가 아직 읽지 않았으면 admission은 거절된다(Kafka는 발행과 반영이 따로다). 이 경우는 여기서 걸러지지 않는다.
        if (outboxDeliverer.hasPending(payment.orderId.value)) {
            throw OrderUnavailableException(null)
        }
        return when (val admission = orderAdmissionRequester.admit(payment)) {
            is Admission.Refused -> {
                paymentUpdater.cancelRefused(payment.id)
                PayAttempt.Refused(admission.reason)
            }
            is Admission.Admitted -> pay(payment, admission.order)
        }
    }

    // 잔액에서 차감한다. 부족하면 결제를 취소한다.
    private fun pay(payment: Payment, order: OrderAdmission): PayAttempt {
        val now = Instant.now(clock)
        return if (walletBalanceChanger.pay(payment.accountId, payment.id, order.amount, now)) {
            PayAttempt.Paid(paymentUpdater.markPaid(payment.id, order, now), created = true)
        } else {
            PayAttempt.Insufficient(paymentUpdater.cancelInsufficient(payment.id, order))
        }
    }
}
