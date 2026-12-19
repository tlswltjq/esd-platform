package com.esd.order.application

import com.esd.order.domain.OrderPaymentAdmitter
import com.esd.order.domain.OrderPaymentValidator
import com.esd.order.domain.OrderReader
import com.esd.order.domain.PaymentAdmission
import java.time.Instant
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. payment가 결제 전에 묻는다. 결제해도 되는 주문이면 PAYMENT_PROCESSING으로 바꾸고 금액을 응답한다.
@Service
class AdmitOrderPayment(
    private val orderPaymentValidator: OrderPaymentValidator,
    private val orderPaymentAdmitter: OrderPaymentAdmitter,
    private val orderReader: OrderReader,
) {
    // 상태 전환과 그 주문의 조회를 한 트랜잭션으로 묶는다. 응답의 금액이 전환한 그 주문의 값이다.
    @Transactional
    fun execute(orderId: String, buyerId: String?, paymentId: String?): PaymentAdmission {
        val request = orderPaymentValidator.validateAdmission(orderId, buyerId, paymentId)
        orderPaymentAdmitter.admit(request, Instant.now())

        val order = orderReader.get(request.buyerId, request.orderId.value)
        return PaymentAdmission(order.id, request.paymentId, order.amount, order.currency, order.expiresAt)
    }
}
