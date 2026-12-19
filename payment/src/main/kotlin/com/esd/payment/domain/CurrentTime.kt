package com.esd.payment.domain

import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 지금 시각(current time)을 준다.
@Component
class CurrentTime {
    // DB(timestamptz)는 마이크로초까지 담는다. 처음 돌려주는 값과 다시 읽은 값이 같도록 미리 맞춘다.
    fun now(): Instant = Instant.now().truncatedTo(ChronoUnit.MICROS)
}
