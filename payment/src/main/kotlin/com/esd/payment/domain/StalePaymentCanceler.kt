package com.esd.payment.domain

import com.esd.payment.storage.PaymentRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

// Implement 레이어. 오래 PROCESSING으로 남은 결제를 취소한다(stale = 오래 방치된, cancel = 취소하다).
// 결제는 요청 하나 안에서 끝난다. 만든 지 payment.stale.after가 지나도록 PROCESSING이면 처리하던 중에 끊긴 것이다.
//   order의 admission을 받은 뒤 끊겼다   -> 주문이 PAYMENT_PROCESSING으로 묶여 있다. 취소를 알려야 풀린다.
//   admission을 받기 전에 끊겼다         -> 주문은 그대로다. 남의 주문 id로 만든 결제도 여기에 든다.
// 둘을 payment의 DB로는 가를 수 없어서 기준 시간은 하나고, 취소 결과는 항상 order에 알린다.
// order는 그 결제로 잡혀 있지 않은 주문의 취소를 그대로 둔다.
@Component
class StalePaymentCanceler(
    private val paymentRepository: PaymentRepository,
    private val outboxAppender: OutboxAppender,
    private val clock: Clock,
    @param:Value("\${payment.stale.after:5m}") private val after: Duration,
) {
    // 가장 오래된 것 하나를 취소하고 결과(CANCELED)를 outbox에 넣는다. 취소했으면 true, 남은 것이 없으면 false다.
    // 한 건이 트랜잭션 하나다. 트랜잭션을 여기서 연다. 한 건이 실패해도 앞에서 취소한 것은 남는다.
    // 행을 잠그고 읽으므로(skip locked) 지금 처리 중인 결제와 다른 인스턴스가 취소하는 결제는 잡히지 않는다.
    // 차감과 PAID는 한 트랜잭션이라, 잠근 뒤에도 PROCESSING인 결제는 차감되지 않은 결제다. 돌려줄 돈이 없다.
    @Transactional
    fun cancelNext(): Boolean {
        val stale = paymentRepository.lockStale(Instant.now(clock).minus(after)) ?: return false
        val canceled = stale.canceled()
        paymentRepository.update(canceled)
        outboxAppender.appendPaymentResult(canceled)
        return true
    }
}
