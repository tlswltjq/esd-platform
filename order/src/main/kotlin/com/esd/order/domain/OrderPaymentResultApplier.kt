package com.esd.order.domain

import com.esd.order.storage.OrderRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. payment가 알린 결제 결과를 주문에 적용한다(apply = 적용하다).
// 주문 행을 잠그고 읽은 뒤(select ... for update) 판단하고 바꾼다. 같은 주문의 다른 전환과 만료는 이 트랜잭션이 끝날 때까지 기다린다.
@Component
class OrderPaymentResultApplier(
    private val orderRepository: OrderRepository,
    private val clock: Clock,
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
    // 이 결과로 방금 PAID가 된 주문을 돌려준다. 그 밖에는 null이다. 이미 PAID였던 주문(같은 결과를 다시 받았다)도 null이다.
    // 호출한 쪽은 돌려받은 주문만 "결제됐다"고 발행한다. 그래서 주문 하나에 한 번만 발행된다.
    fun apply(request: PaymentResultRequest): Order? {
        val order = orderRepository.lock(request.orderId)
        return when (request.outcome) {
            PaymentOutcome.PAID -> close(order, request.paymentId, OrderStatus.PAID)
            PaymentOutcome.FAILED -> close(order, request.paymentId, OrderStatus.FAILED)
            PaymentOutcome.CANCELED -> reopen(order, request.paymentId)
        }
    }

    private fun close(order: Order?, paymentId: PaymentId, status: OrderStatus): Order? {
        if (order == null) {
            throw OrderNotFoundException()
        }
        return when {
            order.isProcessingBy(paymentId) -> closeProcessing(order, status)
            order.isClosedBy(paymentId, status) -> null
            else -> throw OrderNotPayableException()
        }
    }

    private fun closeProcessing(order: Order, status: OrderStatus): Order? {
        if (status == OrderStatus.PAID) {
            // DB(datetime(6))는 마이크로초까지 담는다. Clock이 그 단위로 준다.
            val paid = order.paid(Instant.now(clock))
            orderRepository.update(paid)
            return paid
        }
        orderRepository.update(order.failed())
        return null
    }

    private fun reopen(order: Order?, paymentId: PaymentId): Order? {
        when {
            order == null || order.paymentId != paymentId -> {}
            order.isProcessingBy(paymentId) -> orderRepository.update(order.reopened())
            else -> throw OrderNotPayableException()
        }
        return null
    }
}
