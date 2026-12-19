package com.esd.payment.domain

import com.esd.outbox.OutboxStore
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 전달할 것을 outbox에 넣는다. 종류와 payload를 정하고, 저장은 outbox library(OutboxStore)가 한다.
// 업무 변경과 같은 트랜잭션 안에서 호출한다(PaymentProcessor). 그래야 변경과 전달할 것이 함께 저장되거나 함께 사라진다.
@Component
class OutboxAppender(
    private val outboxStore: OutboxStore,
    private val clock: Clock,
) {
    // 결제 시도에서 끝난 결제(PAID, CANCELED)의 결과. order에 전달할 것이 없는 시도면 넣지 않는다.
    fun appendPaymentResult(attempt: PayAttempt) {
        val payment = attempt.paymentToDeliver() ?: return
        outboxStore.append(OutboxType.PAYMENT_RESULT.name, payment.orderId.value, paymentResultPayload(payment), Instant.now(clock))
    }
}
