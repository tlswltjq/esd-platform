package com.esd.outbox

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.MeterBinder
import java.time.Clock
import java.time.Duration
import java.time.Instant

// outbox가 밀리고 있는지 보여 주는 지표 둘을 등록한다(metrics = 지표).
//   esd.outbox.pending             아직 발행되지 않은 행의 수.
//   esd.outbox.pending.oldest.age  그 가운데 가장 오래된 행이 들어온 뒤로 지난 시간(초). 없으면 0이다.
// 값은 지표를 읽을 때마다 DB에서 센다. 미발행 행에 걸린 partial index를 쓰는 조회 둘이다.
// 인스턴스가 여럿이면 모두 같은 값을 낸다. table 하나를 함께 보기 때문이다. 합치지 말고 max로 본다.
class OutboxMetrics(
    private val outboxStore: OutboxStore,
    private val clock: Clock,
) : MeterBinder {
    override fun bindTo(registry: MeterRegistry) {
        Gauge.builder(PENDING, outboxStore) { it.countPending().toDouble() }
            .description("아직 발행되지 않은 outbox 행의 수")
            .register(registry)
        Gauge.builder(OLDEST_AGE, this) { it.oldestPendingAgeSeconds() }
            .description("가장 오래된 미발행 outbox 행이 들어온 뒤로 지난 시간")
            .baseUnit("seconds")
            .register(registry)
    }

    private fun oldestPendingAgeSeconds(): Double {
        val oldest = outboxStore.findOldestPendingCreatedAt() ?: return 0.0
        return Duration.between(oldest, Instant.now(clock)).toMillis().coerceAtLeast(0) / 1000.0
    }

    companion object {
        const val PENDING = "esd.outbox.pending"
        const val OLDEST_AGE = "esd.outbox.pending.oldest.age"
    }
}
