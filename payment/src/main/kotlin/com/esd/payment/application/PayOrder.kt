package com.esd.payment.application

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.PayResult
import com.esd.payment.domain.PaymentStarter
import com.esd.payment.domain.PaymentProcessor
import com.esd.payment.domain.PaymentRequestValidator
import com.esd.payment.domain.PaymentRetrier
import com.esd.payment.domain.WalletOpener
import org.springframework.stereotype.Service

// Business 레이어. 구매자가 주문을 재화로 결제한다.
//
// 순서는 둘이다. 단계마다 따로 커밋해서, 어디서 끊겨도 같은 요청을 다시 보내면 이어서 처리한다.
// 그래서 execute에는 @Transactional을 붙이지 않는다. 붙이면 두 단계가 한 트랜잭션이 되어 1의 커밋이 2 뒤로 밀린다.
// 트랜잭션은 1과 2의 Implement가 각자 연다.
//   1. 결제 행을 만든다(PROCESSING). 이미 있으면 그것을 쓴다. order를 호출하기 전에 커밋한다.
//      order에는 결제 id가 저장되므로, 그 id의 결제가 payment에 반드시 남아 있어야 한다.
//   2. 결제를 처리하고(admission, 차감) 결과(PAID, CANCELED)를 같은 트랜잭션에 outbox로 넣는다.
//      이 트랜잭션이 커밋되면 outbox library가 그 결과를 한 번 바로 발행해 본다. 응답은 그것을 기다리지 않는다. 남은 것은 relay가 발행한다.
//
// 전에 취소된 결제의 CANCELED가 order에 반영되기를 기다리지 않는다.
// 주문이 아직 그 결제의 몫으로 잡혀 있으면 order가 admission에서 새 결제로 바꿔 잡는다(OrderAdmissionRequester, #493).
@Service
class PayOrder(
    private val paymentRequestValidator: PaymentRequestValidator,
    private val walletOpener: WalletOpener,
    private val paymentRetrier: PaymentRetrier,
    private val paymentStarter: PaymentStarter,
    private val paymentProcessor: PaymentProcessor,
) {
    fun execute(accountId: AccountId, rawOrderId: String?): PayResult {
        val orderId = paymentRequestValidator.validate(rawOrderId)
        // 차감할 잔액 행이 없으면 만들어 둔다(잔액 0). 2의 트랜잭션과 따로 커밋한다.
        walletOpener.openIfAbsent(accountId)
        // 처리하는 사이 그 결제가 취소되면 새 결제로 1부터 다시 한다(PaymentRetrier).
        return paymentRetrier.retryWhileCanceled {
            // 1.
            val started = paymentStarter.startIfAbsent(orderId, accountId)
            // 2.
            started?.let { paymentProcessor.process(it).result() }
        }
    }
}
