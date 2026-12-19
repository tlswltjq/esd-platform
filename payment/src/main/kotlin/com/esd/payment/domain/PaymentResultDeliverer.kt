package com.esd.payment.domain

import org.springframework.stereotype.Component

// Implement 레이어. 끝난 결제의 결과(PAID, CANCELED)를 order에 전달하고, 전달했다고 적는다.
// 트랜잭션 밖에서 호출한다. 결제의 변경을 커밋한 뒤에 전달해야 하기 때문이다.
@Component
class PaymentResultDeliverer(
    private val orderPaymentSender: OrderPaymentSender,
    private val paymentUpdater: PaymentUpdater,
) {
    // 반드시 전달한다. 이미 전달한 결제면 아무것도 하지 않는다.
    // 호출 실패는 OrderUnavailableException으로 나간다. 같은 요청을 다시 보내면 전달부터 이어서 한다.
    fun deliver(payment: Payment) {
        if (payment.resultSent) {
            return
        }
        try {
            orderPaymentSender.sendResult(payment.id, payment.orderId, payment.outcome())
        } catch (e: OrderResultRejectedException) {
            // 취소는 주문이 더는 이 결제의 몫이 아니면 되돌릴 것이 없다. 전달한 것으로 적는다. PAID의 거절은 그대로 나간다.
            if (payment.isPaid()) {
                throw e
            }
        }
        paymentUpdater.markResultSent(payment.id)
    }

    // 전달을 시도한다. 호출 실패는 넘긴다. 전달하지 못한 결과는 같은 주문의 다음 결제 요청이 다시 전달한다.
    fun deliverIfPossible(payment: Payment) {
        try {
            deliver(payment)
        } catch (e: OrderUnavailableException) {
            return
        }
    }
}
