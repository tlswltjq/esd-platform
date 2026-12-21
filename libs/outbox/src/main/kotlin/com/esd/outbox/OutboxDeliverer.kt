package com.esd.outbox

import java.time.Clock
import java.time.Instant

// outbox의 한 건을 잠그고, 보내고, 결과를 적는다.
// 호출한 쪽이 연 transaction 안에서 실행한다. 한 번 호출에 한 건이고, 한 건마다 transaction 하나로 한다.
// 보내는 동안 그 행의 잠금과 DB 연결을 쥔다. 다른 행의 insert나 전달은 막지 않는다.
class OutboxDeliverer(
    private val outboxStore: OutboxStore,
    private val outboxSender: OutboxSender,
    private val clock: Clock,
) {
    // 시도할 시각이 된 것 가운데 가장 먼저 넣은 것을 전달한다. relay가 쓴다.
    fun deliverNextDue(now: Instant): Delivery = deliver(outboxStore.lockNextDue(now), now)

    // 그 key의 가장 먼저 넣은 것을 지금 전달한다. 시도할 시각을 기다리지 않는다.
    // commit 직후의 즉시 전달(OutboxInstantDeliverer)이 쓴다.
    fun deliverNextOf(key: String, now: Instant): Delivery = deliver(outboxStore.lockNextOfKey(key), now)

    // deliverNextOf와 같되, 그 건을 다른 곳에서 전달하는 중이면 끝나기를 기다린다.
    // 기다린 뒤 이미 전달됐으면 NOTHING이고, 전달되지 못하고 남았으면 지금 전달한다.
    fun deliverNextOfWaiting(key: String, now: Instant): Delivery = deliver(outboxStore.lockNextOfKeyWaiting(key), now)

    // 그 key에 아직 끝나지 않은 것이 있는가.
    fun hasPending(key: String): Boolean = outboxStore.countPendingOfKey(key) > 0

    private fun deliver(message: OutboxMessage?, now: Instant): Delivery {
        if (message == null) {
            return Delivery.NOTHING
        }
        return try {
            outboxSender.send(message)
            // 발행에 성공한 시각은 broker의 답을 받은 지금이다. 보내기 전의 시각(now)을 적으면 답을 기다린 시간(최대 5초)이
            // published_at에서 빠져, 넣은 시각과의 차이로 보는 전달 지연이 실제보다 짧게 나온다.
            outboxStore.markPublished(message.id, Instant.now(clock))
            Delivery.DELIVERED
        } catch (e: OutboxUnavailableException) {
            // 간격은 실패를 안 지금부터 센다. 보내기 전의 시각(now)으로 세면, 발행이 broker를 기다리다 실패했을 때(최대 5초)
            // 짧은 간격(1초, 2초)은 이미 지나 있어서 간격 없이 다시 보내게 된다.
            outboxStore.postpone(message.id, Instant.now(clock).plus(OutboxBackoff.after(message.attempts + 1)))
            Delivery.POSTPONED
        }
    }
}
