package com.esd.order.domain

import com.esd.order.storage.OrderRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 결제해도 되는 주문인지 보고, 되면 그 결제의 몫으로 잡는다(admit = 받아들이다).
// 전환은 "지금 상태를 보고 바꾼다"를 DB의 한 문장(조건부 update)으로 한다. 만료와 동시에 와도 하나만 통과한다.
@Component
class OrderPaymentAdmitter(
    private val orderRepository: OrderRepository,
    private val clock: Clock,
) {
    // PENDING이고 만료 전인 그 구매자의 주문을 PAYMENT_PROCESSING으로 바꾼다.
    //   없는 주문, 남의 주문                       -> OrderNotFoundException
    //   같은 결제로 이미 PAYMENT_PROCESSING이다     -> 그대로 둔다. 응답을 못 받아 다시 보낸 요청을 받아 준다.
    //   만료됐다(EXPIRED, 또는 시각이 지난 PENDING)  -> OrderExpiredException
    //   그 밖의 상태, 다른 결제가 진행 중            -> OrderNotPayableException
    fun admit(request: PaymentAdmissionRequest) {
        val now = Instant.now(clock)
        if (orderRepository.admitIfPending(request.orderId, request.buyerId, request.paymentId, now)) {
            return
        }
        val existing = orderRepository.findPaymentState(request.orderId, request.buyerId) ?: throw OrderNotFoundException()
        when (existing.status) {
            OrderStatus.PAYMENT_PROCESSING ->
                if (existing.paymentId != request.paymentId) throw OrderNotPayableException()
            OrderStatus.PENDING, OrderStatus.EXPIRED -> throw OrderExpiredException()
            OrderStatus.PAID, OrderStatus.FAILED -> throw OrderNotPayableException()
        }
    }
}
