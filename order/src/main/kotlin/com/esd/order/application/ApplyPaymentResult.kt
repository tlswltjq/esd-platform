package com.esd.order.application

import com.esd.order.domain.OrderPaymentResultApplier
import com.esd.order.domain.OrderPaymentValidator
import com.esd.order.domain.OrderReader
import com.esd.order.domain.OrderStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. payment가 알린 결제 결과로 주문의 상태를 바꾼다.
@Service
class ApplyPaymentResult(
    private val orderPaymentValidator: OrderPaymentValidator,
    private val orderPaymentResultApplier: OrderPaymentResultApplier,
    private val orderReader: OrderReader,
) {
    // 상태 전환과 그 주문의 조회를 한 트랜잭션으로 묶는다. 응답의 상태가 전환한 뒤의 값이다.
    @Transactional
    fun execute(orderId: String, paymentId: String?, outcome: String?): OrderStatus {
        val request = orderPaymentValidator.validateResult(orderId, paymentId, outcome)
        orderPaymentResultApplier.apply(request)

        return orderReader.getStatus(request.orderId)
    }
}
