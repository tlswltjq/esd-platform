package com.esd.order.application

import com.esd.order.domain.OrderPaymentResultApplier
import com.esd.order.domain.OutboxAppender
import com.esd.order.domain.OrderPaymentValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. payment가 알린 결제 결과로 주문의 상태를 바꾼다. 주문이 PAID가 되면 그 사실을 발행할 것으로 남긴다.
@Service
class ApplyPaymentResult(
    private val orderPaymentValidator: OrderPaymentValidator,
    private val orderPaymentResultApplier: OrderPaymentResultApplier,
    private val outboxAppender: OutboxAppender,
) {
    // 돌려주는 값은 없다. 받는 쪽(PaymentResultConsumer)은 Kafka 메시지라 답할 곳이 없다.
    // 적용한 뒤 주문을 다시 읽지 않는다. 읽으면 그대로 끝내야 할 "없는 주문의 CANCELED"가 OrderNotFoundException이 된다(#471).
    @Transactional
    fun execute(orderId: String, paymentId: String?, outcome: String?) {
        val request = orderPaymentValidator.validateResult(orderId, paymentId, outcome)
        // 방금 PAID가 된 주문만 돌아온다. 상태 변경과 같은 트랜잭션에서 outbox에 넣는다.
        orderPaymentResultApplier.apply(request)?.let { outboxAppender.appendOrderPaid(it) }
    }
}
