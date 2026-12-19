package com.esd.payment.domain

import com.esd.payment.storage.OutboxRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 전달할 것을 outbox에 넣는다.
// Business가 연 트랜잭션 안에서, 그 업무 변경과 함께 호출한다. 그래야 변경과 전달할 것이 함께 저장되거나 함께 사라진다.
@Component
class OutboxAppender(
    private val outboxRepository: OutboxRepository,
) {
    // 끝난 결제(PAID, CANCELED)의 결과.
    fun appendPaymentResult(payment: Payment, now: Instant) {
        outboxRepository.insert(
            OutboxId.generate().value,
            OutboxType.PAYMENT_RESULT.name,
            payment.orderId.value,
            paymentResultPayload(payment),
            now,
        )
    }
}
