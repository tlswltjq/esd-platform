package com.esd.payment.application

import com.esd.payment.domain.Delivery
import com.esd.payment.domain.OutboxDeliverer
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

// Business 레이어. outbox에 쌓인 것을 전달한다(relay). scheduler가 주기마다 호출한다.
// 한 건마다 트랜잭션 하나다. 한 건이 느려도 다른 건의 잠금을 쥐고 있지 않는다.
@Service
class RelayOutbox(
    private val outboxDeliverer: OutboxDeliverer,
    private val transactionTemplate: TransactionTemplate,
) {
    // 시도할 시각이 된 것을 넣은 순서대로 전달한다. 전달한 건수를 돌려준다.
    // 한 회차에 100건까지만 처리한다. 남은 것은 다음 회차가 이어서 한다.
    // 전달하지 못한 건은 다음 시도 시각이 뒤로 밀려 이번 회차에 다시 잡히지 않는다.
    fun execute(): Int {
        var delivered = 0
        repeat(100) {
            // DB(timestamptz)는 마이크로초까지 담는다.
            val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
            val delivery = transactionTemplate.execute { outboxDeliverer.deliverNextDue(now) }
            if (delivery == Delivery.NOTHING) {
                return delivered
            }
            if (delivery == Delivery.DELIVERED) {
                delivered++
            }
        }
        return delivered
    }
}
