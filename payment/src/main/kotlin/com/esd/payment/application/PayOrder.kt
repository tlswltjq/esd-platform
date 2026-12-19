package com.esd.payment.application

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.Admission
import com.esd.payment.domain.Delivery
import com.esd.payment.domain.InsufficientBalanceException
import com.esd.payment.domain.InvalidPaymentRequestException
import com.esd.payment.domain.OrderAdmitter
import com.esd.payment.domain.OrderId
import com.esd.payment.domain.OrderUnavailableException
import com.esd.payment.domain.OutboxAppender
import com.esd.payment.domain.OutboxDeliverer
import com.esd.payment.domain.PayAttempt
import com.esd.payment.domain.PayResult
import com.esd.payment.domain.Payment
import com.esd.payment.domain.PaymentAppender
import com.esd.payment.domain.PaymentUpdater
import com.esd.payment.domain.WalletUpdater
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

// Business 레이어. 구매자가 주문을 재화로 결제한다.
//
// 순서는 넷이다. 단계마다 따로 커밋해서, 어디서 끊겨도 같은 요청을 다시 보내면 이어서 처리한다.
//   1. 그 주문의 outbox에 남은 결과가 있으면 지금 전달해 본다(전에 취소된 결제의 CANCELED가 가야 주문이 PENDING으로 돌아간다).
//   2. 결제 행을 만든다(PROCESSING). 이미 있으면 그것을 쓴다. order를 호출하기 전에 커밋한다.
//      order에는 결제 id가 저장되므로, 그 id의 결제가 payment에 반드시 남아 있어야 한다.
//   3. 결제 행을 잠그고 order에 admission을 요청한 뒤 잔액을 차감한다. 결과(PAID, CANCELED)는 같은 트랜잭션에 outbox로 넣는다.
//   4. 커밋한 뒤 그 결과를 바로 한 번 전달해 본다. 실패해도 응답은 바뀌지 않는다. 남은 것은 relay가 전달한다(RelayOutbox).
//
// 3번은 order의 답을 기다리는 동안(최대 5초) 결제 행의 잠금과 DB 연결을 쥐고 있다.
// 잠금이 없으면 같은 주문의 요청 둘이 엇갈려, 취소된 결제로 주문을 다시 잡아 두는 일이 생긴다.
// 잔액 행은 order의 답을 받은 뒤에 잠그므로 그동안 충전은 막히지 않는다.
@Service
class PayOrder(
    private val paymentAppender: PaymentAppender,
    private val paymentUpdater: PaymentUpdater,
    private val walletUpdater: WalletUpdater,
    private val orderAdmitter: OrderAdmitter,
    private val outboxAppender: OutboxAppender,
    private val outboxDeliverer: OutboxDeliverer,
    private val transactionTemplate: TransactionTemplate,
) {
    fun execute(accountId: AccountId, rawOrderId: String?): PayResult {
        val orderId = OrderId.parse(rawOrderId) ?: throw InvalidPaymentRequestException()
        // 기다리는 사이 결제가 취소되면 새 결제로 다시 한다. 세 번까지 한다.
        repeat(3) {
            // 1.
            deliverNow(orderId)
            when (val step = attempt(accountId, orderId)) {
                is PayAttempt.Paid -> {
                    // 4. 이미 결제한 주문이면 1번에서 시도했다.
                    if (step.created) {
                        deliverNow(orderId)
                    }
                    return PayResult(step.payment, step.created)
                }
                is PayAttempt.Insufficient -> {
                    // 4.
                    deliverNow(orderId)
                    throw InsufficientBalanceException()
                }
                is PayAttempt.Refused -> throw step.reason
                // 기다리는 사이 다른 요청이 이 결제를 취소했다. 새 결제로 처음부터 다시 한다.
                PayAttempt.CanceledMeanwhile -> Unit
            }
        }
        // 같은 주문의 요청이 계속 엇갈렸다. 다시 요청하면 된다.
        throw OrderUnavailableException(null)
    }

    private fun attempt(accountId: AccountId, orderId: OrderId): PayAttempt {
        val now = now()

        // 2. 결제 행.
        val started = transactionTemplate.execute { paymentAppender.startIfAbsent(orderId, accountId, now) }
            ?: return PayAttempt.CanceledMeanwhile

        // 3. 잠금, admission, 차감.
        return transactionTemplate.execute {
            val payment = paymentUpdater.lock(started.id)
            if (payment.isPaid()) {
                // 이미 결제한 주문이다.
                PayAttempt.Paid(payment, created = false)
            } else if (payment.isCanceled()) {
                PayAttempt.CanceledMeanwhile
            } else {
                admitAndPay(payment, now)
            }
        }!!
    }

    private fun admitAndPay(payment: Payment, now: Instant): PayAttempt {
        // 전에 취소된 결제의 CANCELED가 아직 order에 가지 않았다. 주문이 그 결제의 몫으로 잡혀 있어 admission이 거절된다.
        // 거절로 처리하지 않고 502로 끝낸다. 결제는 PROCESSING으로 남고, 전달된 뒤 같은 요청을 다시 보내면 이어서 한다.
        if (outboxDeliverer.hasPending(payment.orderId.value)) {
            throw OrderUnavailableException(null)
        }
        return when (val admission = orderAdmitter.admit(payment)) {
            // 예외로 던지지 않고 값으로 돌려준다. 취소를 커밋한 뒤에 execute가 이유를 던진다.
            is Admission.Refused -> {
                paymentUpdater.cancelRefused(payment.id)
                PayAttempt.Refused(admission.reason)
            }
            is Admission.Admitted ->
                if (walletUpdater.pay(payment.accountId, payment.id, admission.order.amount, now)) {
                    val paid = paymentUpdater.markPaid(payment.id, admission.order, now)
                    outboxAppender.appendPaymentResult(paid, now)
                    PayAttempt.Paid(paid, created = true)
                } else {
                    val canceled = paymentUpdater.cancelInsufficient(payment.id, admission.order)
                    outboxAppender.appendPaymentResult(canceled, now)
                    PayAttempt.Insufficient(canceled)
                }
        }
    }

    // 그 주문의 outbox에 남은 것을 넣은 순서대로 지금 전달해 본다. 한 건마다 트랜잭션 하나다.
    // 전달하지 못하면 그만둔다. 예외를 내지 않는다. 남은 것은 relay가 전달한다.
    private fun deliverNow(orderId: OrderId) {
        // 한 주문에 남은 것은 보통 하나다. 열 건까지만 한다.
        repeat(10) {
            val delivery = transactionTemplate.execute { outboxDeliverer.deliverNextOf(orderId.value, now()) }
            if (delivery == Delivery.NOTHING || delivery == Delivery.POSTPONED) {
                return
            }
        }
    }

    // DB(timestamptz)는 마이크로초까지 담는다.
    private fun now(): Instant = Instant.now().truncatedTo(ChronoUnit.MICROS)
}
