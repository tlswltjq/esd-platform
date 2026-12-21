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
    // 그 계정이 그 주문에 만든 결제 가운데 가장 최근에 취소된 것을 "이 결제가 대신하는 결제"(replaces)로 함께 보낸다.
    // 그 결제의 CANCELED가 order에 아직 반영되지 않아 주문이 그 결제의 몫으로 잡혀 있어도, order가 이 결제로 바꿔 잡는다(#493).
    // 취소되지 않은 결제는 계정과 주문마다 하나라서, 이 결제가 살아 있는 동안 그 값은 바뀌지 않는다. 다시 보내도 같은 요청이다.
    fun admit(payment: Payment): Admission {
        val replaces = paymentRepository.findLastCanceled(payment.orderId, payment.accountId)?.id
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
