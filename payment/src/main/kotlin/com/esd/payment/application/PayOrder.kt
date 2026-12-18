package com.esd.payment.application

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.InsufficientBalanceException
import com.esd.payment.domain.InvalidPaymentRequestException
import com.esd.payment.domain.OrderAdmission
import com.esd.payment.domain.OrderExpiredException
import com.esd.payment.domain.OrderId
import com.esd.payment.domain.OrderNotFoundException
import com.esd.payment.domain.OrderNotPayableException
import com.esd.payment.domain.OrderPaymentSender
import com.esd.payment.domain.OrderResultRejectedException
import com.esd.payment.domain.OrderUnavailableException
import com.esd.payment.domain.PayAttempt
import com.esd.payment.domain.PayResult
import com.esd.payment.domain.Payment
import com.esd.payment.domain.PaymentAppender
import com.esd.payment.domain.PaymentOutcome
import com.esd.payment.domain.PaymentReader
import com.esd.payment.domain.PaymentStatus
import com.esd.payment.domain.PaymentUpdater
import com.esd.payment.domain.WalletUpdater
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

// Business 레이어. 구매자가 주문을 재화로 결제한다.
//
// 순서는 넷이다. 단계마다 따로 커밋해서, 어디서 끊겨도 같은 요청을 다시 보내면 이어서 처리한다.
//   1. 전에 취소됐는데 order에 전달하지 못한 결제가 있으면 먼저 전달한다(주문이 PENDING으로 돌아간다).
//   2. 결제 행을 만든다(PROCESSING). 이미 있으면 그것을 쓴다. order를 호출하기 전에 커밋한다.
//      order에는 결제 id가 저장되므로, 그 id의 결제가 payment에 반드시 남아 있어야 한다.
//   3. 결제 행을 잠그고 order에 admission을 요청한 뒤 잔액을 차감한다. 트랜잭션 하나다.
//   4. 결과(PAID, CANCELED)를 order에 전달한다. 차감을 커밋한 뒤에 한다.
//
// 3번은 order의 답을 기다리는 동안(최대 5초) 결제 행의 잠금과 DB 연결을 쥐고 있다.
// 잠금이 없으면 같은 주문의 요청 둘이 엇갈려, 취소된 결제로 주문을 다시 잡아 두는 일이 생긴다.
// 잔액 행은 order의 답을 받은 뒤에 잠그므로 그동안 충전은 막히지 않는다.
@Service
class PayOrder(
    private val paymentReader: PaymentReader,
    private val paymentAppender: PaymentAppender,
    private val paymentUpdater: PaymentUpdater,
    private val walletUpdater: WalletUpdater,
    private val orderPaymentSender: OrderPaymentSender,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun execute(accountId: AccountId, rawOrderId: String?): PayResult {
        val orderId = OrderId.parse(rawOrderId) ?: throw InvalidPaymentRequestException()
        // 기다리는 사이 결제가 취소되면 새 결제로 다시 한다. 세 번까지 한다.
        repeat(3) {
            when (val step = attempt(accountId, orderId)) {
                is PayAttempt.Paid -> {
                    sendPaid(step.payment)
                    return PayResult(step.payment, step.created)
                }
                is PayAttempt.Insufficient -> {
                    sendCanceled(step.payment)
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
        // DB(timestamptz)는 마이크로초까지 담는다.
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)

        // 1. 전달하지 못한 취소. 전달에 실패하면 여기서 끝난다(502). 주문이 아직 잡혀 있어 새 결제를 받지 못하기 때문이다.
        paymentReader.findUnsentCanceled(orderId, accountId).forEach { sendCanceled(it, required = true) }

        // 2. 결제 행.
        val started = transactionTemplate.execute { paymentAppender.startIfAbsent(orderId, accountId, now) }
            ?: return PayAttempt.CanceledMeanwhile
        // 다른 계정이 그 주문으로 결제를 만들어 뒀다. 남의 주문이다.
        if (started.accountId != accountId) {
            throw OrderNotFoundException()
        }

        // 3. 잠금, admission, 차감.
        return transactionTemplate.execute {
            val payment = paymentUpdater.lock(started.id)
            // enum의 when은 컴파일러가 보조 class를 만들어 LayerRulesTest에 걸린다. if로 가린다.
            if (payment.status == PaymentStatus.PAID) {
                // 이미 결제한 주문이다. 결과 전달만 남았을 수 있다.
                PayAttempt.Paid(payment, created = false)
            } else if (payment.status == PaymentStatus.CANCELED) {
                PayAttempt.CanceledMeanwhile
            } else {
                admitAndPay(payment, now)
            }
        }!!
    }

    private fun admitAndPay(payment: Payment, now: Instant): PayAttempt {
        val admission = try {
            orderPaymentSender.admit(payment.id, payment.orderId, payment.accountId)
        } catch (e: OrderNotFoundException) {
            return refuse(payment, e)
        } catch (e: OrderExpiredException) {
            return refuse(payment, e)
        } catch (e: OrderNotPayableException) {
            return refuse(payment, e)
        }
        // 1 캐시는 1원이다. 다른 통화나 0 이하의 금액으로는 차감하지 않는다. 결제는 PROCESSING으로 남는다.
        if (!admission.isPayableWithWallet()) {
            log.error("order가 결제할 수 없는 금액을 응답했다.")
            throw OrderUnavailableException(null)
        }

        walletUpdater.lock(payment.accountId, now)
        if (!walletUpdater.pay(payment.accountId, payment.id, admission.amount, now)) {
            // 주문은 이 결제의 몫으로 잡혀 있다. 취소를 order에 전달해야 다시 결제할 수 있다.
            paymentUpdater.cancel(payment.id, admission, resultSent = false)
            return PayAttempt.Insufficient(payment)
        }
        return PayAttempt.Paid(paymentUpdater.markPaid(payment.id, admission, now), created = true)
    }

    // order가 주문을 이 결제의 몫으로 잡지 않았다. 알릴 것이 없으니 전달한 것으로 적고 끝낸다.
    private fun refuse(payment: Payment, reason: RuntimeException): PayAttempt {
        paymentUpdater.cancel(payment.id, admission = null, resultSent = true)
        return PayAttempt.Refused(reason)
    }

    // 4. 전달에 실패하면 예외가 나간다(502). 차감은 이미 커밋됐고, 같은 요청을 다시 보내면 전달부터 이어서 한다.
    private fun sendPaid(payment: Payment) {
        if (payment.resultSent) {
            return
        }
        orderPaymentSender.sendResult(payment.id, payment.orderId, PaymentOutcome.PAID)
        paymentUpdater.markResultSent(payment.id)
    }

    // required가 false면 전달 실패를 넘긴다. 구매자에게는 잔액 부족을 응답하고, 전달은 다음 요청의 1번에서 다시 한다.
    private fun sendCanceled(payment: Payment, required: Boolean = false) {
        try {
            orderPaymentSender.sendResult(payment.id, payment.orderId, PaymentOutcome.CANCELED)
        } catch (e: OrderResultRejectedException) {
            // 주문이 더는 이 결제의 몫이 아니다. 되돌릴 것이 없다.
        } catch (e: OrderUnavailableException) {
            if (required) {
                throw e
            }
            return
        }
        paymentUpdater.markResultSent(payment.id)
    }
}
