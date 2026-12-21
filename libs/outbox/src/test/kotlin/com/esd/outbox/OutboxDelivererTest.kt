package com.esd.outbox

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

// 결과를 적는 시각은 보내기 전이 아니라 결과를 안 뒤의 시각이다.
class OutboxDelivererTest {
    private val start: Instant = Instant.parse("2026-01-01T00:00:00Z")
    private val clock = MovableClock(start)
    private val outboxStore = mock(OutboxStore::class.java)
    private val message = OutboxMessage(
        id = "obx_1",
        type = "T",
        key = "k1",
        payload = "{}",
        createdAt = start,
        attempts = 0,
        nextAttemptAt = start,
        publishedAt = null,
    )

    @Test
    @DisplayName("발행에 4초가 걸리면 published_at은 보내기 전 시각이 아니라 4초 뒤의 시각이다")
    fun marksPublishedAtTheTimeSendReturned() {
        `when`(outboxStore.lockNextDue(start)).thenReturn(message)
        val sender = object : OutboxSender {
            override fun send(message: OutboxMessage) = clock.advance(Duration.ofSeconds(4))
        }

        val delivery = OutboxDeliverer(outboxStore, sender, clock).deliverNextDue(start)

        assertEquals(Delivery.DELIVERED, delivery)
        verify(outboxStore).markPublished("obx_1", start.plusSeconds(4))
    }

    @Test
    @DisplayName("발행이 4초 뒤에 실패하면 다음 시도는 실패를 안 시각에서 1초 뒤다")
    fun postponesFromTheTimeSendFailed() {
        `when`(outboxStore.lockNextDue(start)).thenReturn(message)
        val sender = object : OutboxSender {
            override fun send(message: OutboxMessage) {
                clock.advance(Duration.ofSeconds(4))
                throw OutboxUnavailableException(null)
            }
        }

        val delivery = OutboxDeliverer(outboxStore, sender, clock).deliverNextDue(start)

        assertEquals(Delivery.POSTPONED, delivery)
        verify(outboxStore).postpone("obx_1", start.plusSeconds(5))
    }

    // 테스트가 시각을 앞으로 옮길 수 있는 시계.
    private class MovableClock(private var now: Instant) : Clock() {
        fun advance(duration: Duration) {
            now = now.plus(duration)
        }

        override fun instant(): Instant = now

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = this
    }
}
