package com.esd.payment.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class StalePaymentSweeperTest {
    private val stalePaymentCanceler: StalePaymentCanceler = mock(StalePaymentCanceler::class.java)
    private val stalePaymentSweeper = StalePaymentSweeper(stalePaymentCanceler)

    @Test
    @DisplayName("남은 것이 없을 때까지 한 건씩 취소하고 취소한 건수를 돌려준다")
    fun sweepsUntilNothingLeft() {
        `when`(stalePaymentCanceler.cancelNext()).thenReturn(true, true, false)

        assertEquals(2, stalePaymentSweeper.sweep())
        verify(stalePaymentCanceler, times(3)).cancelNext()
    }

    @Test
    @DisplayName("한 회차에 100건까지만 취소한다")
    fun stopsAtRoundLimit() {
        `when`(stalePaymentCanceler.cancelNext()).thenReturn(true)

        assertEquals(100, stalePaymentSweeper.sweep())
        verify(stalePaymentCanceler, times(100)).cancelNext()
    }
}
