package com.esd.payment.domain

import com.esd.payment.storage.PaymentRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

// Implement 레이어. order에 주문을 결제의 몫으로 잡아 달라고(admission) 요청한다.
@Component
class OrderAdmissionRequester(
    private val orderPaymentSender: OrderPaymentSender,
    private val paymentRepository: PaymentRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // order의 거절은 값(Refused)으로 돌려준다. 호출한 쪽이 결제를 취소하고 커밋한 뒤에 그 이유를 응답할 수 있다.
    // 호출 실패와 결제할 수 없는 금액은 OrderUnavailableException이다.
    //
    // 그 계정이 그 주문에 만든 취소된 결제를 모두 "이 결제가 대신하는 결제"(replaces)로 함께 보낸다.
    // 그 가운데 하나의 CANCELED가 order에 아직 반영되지 않아 주문이 그 결제의 몫으로 잡혀 있어도, order가 이 결제로 바꿔 잡는다(#493).
    // 가장 최근 것 하나만 보내면 안 된다(#517). 주문을 잡고 있는 결제가 그것이 아닐 수 있다.
    //   결제 A가 취소됐고 그 CANCELED가 늦는다. 다음 결제 B는 order에 닿기 전에 끊겨 자동 취소됐다(StalePaymentCanceler).
    //   주문은 A의 몫인데 가장 최근에 취소된 것은 B다.
    // 목록의 결제는 모두 취소가 확정된 것이라 무엇이 주문을 잡고 있든 바꿔 잡아도 된다.
    fun admit(payment: Payment): Admission {
        val replaces = paymentRepository.findCanceledIds(payment.orderId, payment.accountId)
        val order = try {
            orderPaymentSender.admit(payment.id, payment.orderId, payment.accountId, replaces)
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
