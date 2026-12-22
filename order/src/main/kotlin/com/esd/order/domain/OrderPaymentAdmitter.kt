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
    //   취소된 앞 결제들(replaces) 가운데 하나로 PAYMENT_PROCESSING이다 -> 만료 전이면 이 결제로 바꿔 잡는다(#493, #517).
    //     앞 결제의 CANCELED는 Kafka로 와서 늦을 수 있다. 그 반영을 기다리지 않고 다시 결제할 수 있게 한다.
    //     payment는 앞 결제가 취소된 뒤에만 새 결제를 만든다. 그래서 order는 replaces가 취소됐다는 payment의 말을 믿는다.
    //     늦게 닿은 옛 admission은 지금 결제가 그 replaces에 없어 바꾸지 못한다. 취소되지 않은 결제는 어떤 replaces에도 들지 않는다. 뒤늦게 온 앞 결제의 CANCELED는 그대로 둔다(OrderPaymentResultApplier).
    //   만료됐다(EXPIRED, 또는 시각이 지난 PENDING, 시각이 지나 바꿔 잡지 못했다) -> OrderExpiredException
    //   그 밖의 상태, 다른 결제가 진행 중            -> OrderNotPayableException
    // 받아들였으면 결제할 금액과 만료 시각을 돌려준다. 호출한 쪽의 트랜잭션 안에서 전환한 그 주문의 값이다.
    fun admit(request: PaymentAdmissionRequest): PaymentAdmission {
        hold(request)
        val order = orderRepository.find(request.orderId, request.buyerId) ?: throw OrderNotFoundException()
        return PaymentAdmission(order.id, request.paymentId, order.amount, order.currency, order.expiresAt)
    }

    private fun hold(request: PaymentAdmissionRequest) {
        // 조건부 update가 실패한 뒤 읽은 주문이 PENDING이면 둘 중 하나다. 만료 시각이 지났거나,
        // update와 조회 사이에 앞 결제가 취소돼 PENDING으로 돌아왔다. 한 번 더 시도해 가른다.
        // 두 번째에도 PENDING이면 만료 시각이 지난 것으로 본다.
        // MySQL(REPEATABLE READ)에서는 조건부 update가 0행이어도 id로 찾은 그 주문 행의 잠금을 트랜잭션 끝까지 쥔다.
        // 그래서 첫 update 뒤에는 다른 트랜잭션이 이 주문을 바꾸지 못하고, 그 뒤의 조회는 최신 값을 본다(#502).
        repeat(2) {
            val now = Instant.now(clock)
            if (orderRepository.admitIfPending(request.orderId, request.buyerId, request.paymentId, now)) {
                return
            }
            if (request.replaces.isNotEmpty() && orderRepository.replacePayment(request.orderId, request.buyerId, request.replaces, request.paymentId, now)) {
                return
            }
            val existing = orderRepository.findPaymentState(request.orderId, request.buyerId) ?: throw OrderNotFoundException()
            when (existing.status) {
                OrderStatus.PAYMENT_PROCESSING -> when (existing.paymentId) {
                    request.paymentId -> return
                    // 바꿔 잡을 결제인데 바꾸지 못했다. 만료 시각이 지난 것이다. 앞 결제의 CANCELED가 오면 PENDING을 거쳐 만료된다.
                    in request.replaces -> throw OrderExpiredException()
                    else -> throw OrderNotPayableException()
                }
                OrderStatus.EXPIRED -> throw OrderExpiredException()
                OrderStatus.PAID, OrderStatus.FAILED -> throw OrderNotPayableException()
                OrderStatus.PENDING -> {}
            }
        }
        throw OrderExpiredException()
    }
}
