package com.esd.payment.domain

import com.esd.payment.storage.PaymentRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

// Implement 레이어. 결제 생성을 맡는다.
@Component
class PaymentAppender(
    private val paymentRepository: PaymentRepository,
    private val currentTime: CurrentTime,
) {
    // 그 주문의 취소되지 않은 결제를 돌려준다. 없으면 PROCESSING으로 만든다.
    // 같은 주문의 요청이 동시에 와도 하나만 생기고 모두 같은 결제를 받는다.
    // 트랜잭션을 여기서 연다. 돌아오면 결제 행이 커밋돼 있어서, 그 뒤에 order를 호출해도 order에만 있는 결제 id가 생기지 않는다.
    // 만들지 못했는데 읽을 때는 없으면 null이다. 먼저 있던 결제가 그 사이에 취소된 것이다. 다시 호출하면 된다.
    // 다른 계정이 그 주문으로 만들어 둔 결제가 있으면 남의 주문이다. OrderNotFoundException이다.
    @Transactional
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
