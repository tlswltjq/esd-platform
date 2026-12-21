package com.esd.outbox

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock

class OutboxMetricsTest {
    private val now: Instant = Instant.parse("2026-01-01T00:01:30Z")
    private val outboxStore = mock(OutboxStore::class.java)
    private val registry = SimpleMeterRegistry().also { OutboxMetrics(outboxStore, Clock.fixed(now, ZoneOffset.UTC)).bindTo(it) }

    @Test
    @DisplayName("미발행 행의 수와 가장 오래된 행의 나이(초)를 낸다")
    fun reportsPendingCountAndOldestAge() {
        `when`(outboxStore.countPending()).thenReturn(3)
        `when`(outboxStore.findOldestPendingCreatedAt()).thenReturn(Instant.parse("2026-01-01T00:00:00Z"))

        assertEquals(3.0, registry.get(OutboxMetrics.PENDING).gauge().value())
        assertEquals(90.0, registry.get(OutboxMetrics.OLDEST_AGE).gauge().value())
    }

    @Test
    @DisplayName("미발행 행이 없으면 나이는 0이다")
    fun reportsZeroAgeWhenNothingIsPending() {
        `when`(outboxStore.countPending()).thenReturn(0)
        `when`(outboxStore.findOldestPendingCreatedAt()).thenReturn(null)

        assertEquals(0.0, registry.get(OutboxMetrics.PENDING).gauge().value())
        assertEquals(0.0, registry.get(OutboxMetrics.OLDEST_AGE).gauge().value())
    }
}
