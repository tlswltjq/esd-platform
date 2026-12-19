package com.esd.payment.domain

import com.esd.payment.storage.OutboxEntity
import com.esd.payment.storage.OutboxRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. outbox의 한 건을 잠그고, 보내고, 결과를 적는다.
// Business가 연 트랜잭션 안에서 호출한다. 한 번 호출에 한 건이고, 한 건마다 트랜잭션 하나다.
// 보내는 동안(최대 5초) 그 행의 잠금과 DB 연결을 쥔다. 다른 행의 insert나 전달은 막지 않는다.
@Component
class OutboxDeliverer(
    private val outboxRepository: OutboxRepository,
    private val outboxSender: OutboxSender,
) {
    // 시도할 시각이 된 것 가운데 가장 먼저 넣은 것을 전달한다. relay가 쓴다.
    fun deliverNextDue(now: Instant): Delivery = deliver(outboxRepository.lockNextDue(now), now)

    // 그 key의 가장 먼저 넣은 것을 지금 전달한다. 시도할 시각을 기다리지 않는다.
    fun deliverNextOf(key: String, now: Instant): Delivery = deliver(outboxRepository.lockNextOfKey(key), now)

    // 그 key에 아직 끝나지 않은 것이 있는가.
    fun hasPending(key: String): Boolean = outboxRepository.countPendingOfKey(key) > 0

    private fun deliver(entity: OutboxEntity?, now: Instant): Delivery {
        if (entity == null) {
            return Delivery.NOTHING
        }
        entity.attempts += 1
        return try {
            outboxSender.send(entity.toMessage())
            entity.publishedAt = now
            Delivery.DELIVERED
        } catch (e: OutboxRejectedException) {
            entity.failedAt = now
            entity.failedStatus = e.status
            Delivery.REJECTED
        } catch (e: OutboxUnavailableException) {
            entity.nextAttemptAt = now.plus(OutboxBackoff.after(entity.attempts))
            Delivery.POSTPONED
        }
    }

    private fun OutboxEntity.toMessage(): OutboxMessage = OutboxMessage(
        id = OutboxId(outboxId),
        type = OutboxType.valueOf(type),
        key = key,
        payload = payload,
        attempts = attempts,
        createdAt = createdAt,
    )
}
