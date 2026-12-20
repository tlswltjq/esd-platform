package com.esd.order.domain

import com.esd.order.storage.OrderRepository
import org.springframework.stereotype.Component

// Implement 레이어. payment가 알린 결제 결과를 주문에 적용한다(apply = 적용하다).
// 전환은 "지금 상태를 보고 바꾼다"를 DB의 한 문장(조건부 update)으로 한다. 만료와 동시에 와도 하나만 통과한다.
@Component
class OrderPaymentResultApplier(
    private val orderRepository: OrderRepository,
) {
    // 그 결제로 PAYMENT_PROCESSING인 주문에 결과를 적용한다.
    //   PAID, FAILED
    //     없는 주문                      -> OrderNotFoundException
    //     이미 같은 결과가 적용돼 있다     -> 그대로 둔다.
    //     그 밖(다른 결제, 다른 결과)      -> OrderNotPayableException
    //   CANCELED
    //     그 결제로 끝난 주문(PAID, FAILED) -> OrderNotPayableException. 끝낸 결제가 취소됐다는 것은 두 서비스가 어긋난 것이다.
    //     그 밖                           -> 그대로 둔다. 되돌릴 것이 없다.
    //       이미 되돌린 주문, 그 결제를 받아들인 적이 없는 주문, 없는 주문이 여기에 든다.
    //       payment는 admission을 받기 전에 끊긴 결제도 취소하고 알린다(#463). 남의 주문 id나 없는 주문 id로 만든 결제도 그렇다.
    fun apply(request: PaymentResultRequest) {
        val orderId = request.orderId
        val paymentId = request.paymentId
        val applied = when (request.outcome) {
            PaymentOutcome.PAID -> orderRepository.closeIfProcessing(orderId, paymentId, OrderStatus.PAID)
            PaymentOutcome.FAILED -> orderRepository.closeIfProcessing(orderId, paymentId, OrderStatus.FAILED)
            PaymentOutcome.CANCELED -> orderRepository.reopenIfProcessing(orderId, paymentId)
        }
        if (applied) {
            return
        }
        val existing = orderRepository.findPaymentState(orderId)
        val acceptable = when (request.outcome) {
            PaymentOutcome.PAID -> closedBy(existing, paymentId, OrderStatus.PAID)
            PaymentOutcome.FAILED -> closedBy(existing, paymentId, OrderStatus.FAILED)
            PaymentOutcome.CANCELED -> existing == null || existing.paymentId != paymentId
        }
        if (!acceptable) {
            throw OrderNotPayableException()
        }
    }

    // 그 결제로 그 상태가 된 주문인가. 없는 주문이면 OrderNotFoundException이다.
    private fun closedBy(existing: OrderPaymentState?, paymentId: PaymentId, status: OrderStatus): Boolean {
        val state = existing ?: throw OrderNotFoundException()
        return state.status == status && state.paymentId == paymentId
    }
}
