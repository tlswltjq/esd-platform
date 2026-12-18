package com.esd.order.domain

import com.esd.order.storage.OrderRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 결제에 따른 주문 상태 전환을 맡는다.
// 전환은 모두 "지금 상태를 보고 바꾼다"를 DB의 한 문장(조건부 update)으로 한다. 만료와 동시에 와도 하나만 통과한다.
@Component
class OrderPaymentUpdater(
    private val orderRepository: OrderRepository,
) {
    // PENDING이고 만료 전인 그 구매자의 주문을 PAYMENT_PROCESSING으로 바꾼다.
    //   없는 주문, 남의 주문                       -> OrderNotFoundException
    //   같은 결제로 이미 PAYMENT_PROCESSING이다     -> 그대로 둔다. 응답을 못 받아 다시 보낸 요청을 받아 준다.
    //   만료됐다(EXPIRED, 또는 시각이 지난 PENDING)  -> OrderExpiredException
    //   그 밖의 상태, 다른 결제가 진행 중            -> OrderNotPayableException
    fun admit(request: PaymentAdmissionRequest, now: Instant) {
        val admitted = orderRepository.admitIfPending(request.orderId.value, request.buyerId.value, request.paymentId.value, now)
        if (admitted == 1) {
            return
        }
        val existing = orderRepository.findByOrderIdAndBuyerId(request.orderId.value, request.buyerId.value) ?: throw OrderNotFoundException()
        when (OrderStatus.valueOf(existing.status)) {
            OrderStatus.PAYMENT_PROCESSING ->
                if (existing.paymentId != request.paymentId.value) throw OrderNotPayableException()
            OrderStatus.PENDING, OrderStatus.EXPIRED -> throw OrderExpiredException()
            OrderStatus.PAID, OrderStatus.FAILED -> throw OrderNotPayableException()
        }
    }

    // 그 결제로 PAYMENT_PROCESSING인 주문에 결과를 적용한다.
    //   없는 주문                        -> OrderNotFoundException
    //   이미 같은 결과가 적용돼 있다       -> 그대로 둔다.
    //   그 밖(다른 결제, 다른 결과)        -> OrderNotPayableException
    fun apply(request: PaymentResultRequest) {
        val orderId = request.orderId.value
        val paymentId = request.paymentId.value
        val applied = when (request.outcome) {
            PaymentOutcome.PAID -> orderRepository.closeIfProcessing(orderId, paymentId, OrderStatus.PAID.name)
            PaymentOutcome.FAILED -> orderRepository.closeIfProcessing(orderId, paymentId, OrderStatus.FAILED.name)
            PaymentOutcome.CANCELED -> orderRepository.reopenIfProcessing(orderId, paymentId)
        }
        if (applied == 1) {
            return
        }
        val existing = orderRepository.findById(orderId).orElseThrow { OrderNotFoundException() }
        val status = OrderStatus.valueOf(existing.status)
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
