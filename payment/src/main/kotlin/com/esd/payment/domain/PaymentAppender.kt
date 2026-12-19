package com.esd.payment.domain

import com.esd.payment.storage.PaymentRepository
import org.springframework.stereotype.Component

// Implement 레이어. 결제 생성을 맡는다.
@Component
class PaymentAppender(
    private val paymentRepository: PaymentRepository,
    private val currentTime: CurrentTime,
) {
    // 그 주문의 취소되지 않은 결제를 돌려준다. 없으면 PROCESSING으로 만든다.
    // 같은 주문의 요청이 동시에 와도 하나만 생기고 모두 같은 결제를 받는다. Business가 연 트랜잭션 안에서 호출한다.
    // 만들지 못했는데 읽을 때는 없으면 null이다. 먼저 있던 결제가 그 사이에 취소된 것이다. 다시 호출하면 된다.
    // 다른 계정이 그 주문으로 만들어 둔 결제가 있으면 남의 주문이다. OrderNotFoundException이다.
    fun startIfAbsent(orderId: OrderId, accountId: AccountId): Payment? {
        paymentRepository.insertIfAbsent(
            PaymentId.generate().value, orderId.value, accountId.value, PaymentMethod.WALLET.name, currentTime.now(),
        )
        val payment = paymentRepository.findActiveByOrderId(orderId.value)?.toPayment() ?: return null
        if (payment.accountId != accountId) {
            throw OrderNotFoundException()
        }
        return payment
    }
}
