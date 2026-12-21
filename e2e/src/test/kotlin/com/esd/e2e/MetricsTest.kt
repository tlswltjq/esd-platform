package com.esd.e2e

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.UUID

// 실제로 띄운 서비스가 지표를 /actuator/prometheus로 내는지 확인한다(#473).
// 서비스의 테스트에서는 지표 내보내기가 꺼져 있어 이 경로를 볼 수 없다.
class MetricsTest {
    @Test
    @DisplayName("payment는 outbox의 미발행 건수와 가장 오래된 행의 나이를 지표로 낸다")
    fun paymentExposesOutboxMetrics() {
        val metrics = Platform.payments[0].metrics()

        assertThat(value(metrics, "esd_outbox_pending")).isNotNull()
        assertThat(value(metrics, "esd_outbox_pending_oldest_age_seconds")).isNotNull()
        // admission을 기다리는 동안 쥐는 DB 연결은 Hikari 지표로 본다.
        assertThat(metrics).contains("hikaricp_connections_active")
    }

    @Test
    @DisplayName("order가 넘긴 결제 결과는 dead letter 지표에 잡힌다")
    fun orderCountsDeadLetters() {
        val before = deadLetters()
        val key = "e2e-" + UUID.randomUUID()

        Kafka.publish(Kafka.PAYMENT_RESULT, key, "not json")

        eventually({ "dead letter topic: " + Kafka.read(Kafka.PAYMENT_RESULT_DLT).filter { it.key() == key }.map { it.value() } }) {
            assertThat(deadLetters()).isEqualTo(before + 1)
        }
    }

    private fun deadLetters(): Double =
        value(Platform.order.metrics(), "esd_consumer_dead_letter_total") { it.contains("topic=\"${Kafka.PAYMENT_RESULT}\"") } ?: 0.0

    // 그 이름의 지표 한 줄의 값. 없으면 null이다.
    private fun value(metrics: String, name: String, matches: (String) -> Boolean = { true }): Double? =
        metrics.lineSequence()
            .filter { it.startsWith("$name ") || it.startsWith("$name{") }
            .firstOrNull(matches)
            ?.substringAfterLast(' ')?.toDouble()
}
