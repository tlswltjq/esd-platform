package com.esd.payment.application

import com.esd.outbox.OutboxInstantDeliverer
import com.esd.payment.domain.AccountId
import com.esd.payment.domain.OrderUnavailableException
import com.esd.payment.domain.OutboxAppender
import com.esd.payment.domain.PayResult
import com.esd.payment.domain.PaymentAppender
import com.esd.payment.domain.PaymentProcessor
import com.esd.payment.domain.PaymentRequestValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

// Business 레이어. 구매자가 주문을 재화로 결제한다.
//
// 순서는 셋이다. 단계마다 따로 커밋해서, 어디서 끊겨도 같은 요청을 다시 보내면 이어서 처리한다.
// 그래서 @Transactional 하나로 묶지 않고 TransactionTemplate으로 단계별 트랜잭션을 연다.
//   1. 그 주문의 outbox에 남은 결과가 있으면 지금 전달한다(전에 취소된 결제의 CANCELED가 가야 주문이 PENDING으로 돌아간다).
//      다른 thread가 그 결과를 전달하는 중이면 끝나기를 기다린다.
//   2. 결제 행을 만든다(PROCESSING). 이미 있으면 그것을 쓴다. order를 호출하기 전에 커밋한다.
//      order에는 결제 id가 저장되므로, 그 id의 결제가 payment에 반드시 남아 있어야 한다.
//   3. 결제를 처리하고(admission, 차감) 결과(PAID, CANCELED)를 같은 트랜잭션에 outbox로 넣는다.
//      이 트랜잭션이 커밋되면 outbox library가 그 결과를 한 번 바로 전달해 본다. 응답은 그 전달을 기다리지 않는다. 남은 것은 relay가 전달한다.
@Service
class PayOrder(
    private val paymentRequestValidator: PaymentRequestValidator,
    private val paymentAppender: PaymentAppender,
    private val paymentProcessor: PaymentProcessor,
    private val outboxAppender: OutboxAppender,
    private val outboxInstantDeliverer: OutboxInstantDeliverer,
    private val transactionTemplate: TransactionTemplate,
) {
    fun execute(accountId: AccountId, rawOrderId: String?): PayResult {
        val orderId = paymentRequestValidator.validate(rawOrderId)
        // 기다리는 사이 다른 요청이 결제를 취소하면 새 결제로 처음부터 다시 한다. 세 번까지 한다.
        repeat(3) {
            // 1.
            outboxInstantDeliverer.deliverNow(orderId.value)
            // 2.
            val started = transactionTemplate.execute { paymentAppender.startIfAbsent(orderId, accountId) }
            if (started != null) {
                // 3.
                val attempt = transactionTemplate.execute {
                    paymentProcessor.process(started).also { outboxAppender.appendPaymentResult(it) }
                }!!
                attempt.result()?.let { return it }
            }
        }
        // 같은 주문의 요청이 계속 엇갈렸다. 다시 요청하면 된다.
        throw OrderUnavailableException(null)
    }
}
