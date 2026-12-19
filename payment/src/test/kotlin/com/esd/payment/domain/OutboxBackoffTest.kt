package com.esd.payment.domain

import java.time.Duration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class OutboxBackoffTest {
    @Test
    @DisplayName("재시도 간격은 1초에서 시작해 두 배씩 늘고 5분을 넘지 않는다")
    fun doublesUpToFiveMinutes() {
        assertEquals(listOf(1L, 2, 4, 8, 16), (1..5).map { OutboxBackoff.after(it).seconds })
        assertEquals(Duration.ofSeconds(256), OutboxBackoff.after(9))
        assertEquals(Duration.ofMinutes(5), OutboxBackoff.after(10))
        assertEquals(Duration.ofMinutes(5), OutboxBackoff.after(1000))
    }
}
