package com.esd.payment.domain

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

// Implement 레이어. order에 주문을 결제의 몫으로 잡아 달라고(admission) 요청한다.
@Component
class OrderAdmissionRequester(
    private val orderPaymentSender: OrderPaymentSender,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // order의 거절은 값(Refused)으로 돌려준다. 호출한 쪽이 결제를 취소하고 커밋한 뒤에 그 이유를 응답할 수 있다.
    // 호출 실패와 결제할 수 없는 금액은 OrderUnavailableException이다.
    fun admit(payment: Payment): Admission {
        val order = try {
            orderPaymentSender.admit(payment.id, payment.orderId, payment.accountId)
        } catch (e: OrderRefusedException) {
            return Admission.Refused(e)
        }
        // 1 캐시는 1원이다. 다른 통화나 0 이하의 금액으로는 차감하지 않는다.
        if (!order.isPayableWithWallet()) {
            log.error("order가 결제할 수 없는 금액을 응답했다.")
            throw OrderUnavailableException(null)
        }
        return Admission.Admitted(order)
    }
}
