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
    //   없는 주문                        -> OrderNotFoundException
    //   이미 같은 결과가 적용돼 있다       -> 그대로 둔다.
    //   그 밖(다른 결제, 다른 결과)        -> OrderNotPayableException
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
        val existing = orderRepository.findPaymentState(orderId) ?: throw OrderNotFoundException()
        val status = existing.status
        val alreadyApplied = when (request.outcome) {
            PaymentOutcome.PAID -> status == OrderStatus.PAID && existing.paymentId == paymentId
            PaymentOutcome.FAILED -> status == OrderStatus.FAILED && existing.paymentId == paymentId
            // 취소된 주문은 결제 id를 비운다. 그 뒤 만료됐을 수도 있다.
            PaymentOutcome.CANCELED -> (status == OrderStatus.PENDING || status == OrderStatus.EXPIRED) && existing.paymentId == null
        }
        if (!alreadyApplied) {
            throw OrderNotPayableException()
        }
    }
}
