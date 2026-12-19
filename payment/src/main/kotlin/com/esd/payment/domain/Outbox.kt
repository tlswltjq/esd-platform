package com.esd.payment.domain

import java.time.Duration
import java.time.Instant
import java.util.UUID

// outbox: 다른 서비스에 전달할 것을 업무 변경과 같은 transaction에 저장해 두는 table.
// relay: outbox에 쌓인 것을 꺼내 전달하는 쪽.

@JvmInline
value class OutboxId(val value: String) {
    companion object {
        fun generate(): OutboxId = OutboxId("obx_" + UUID.randomUUID().toString().replace("-", ""))
    }
}

// 전달할 것의 종류.
enum class OutboxType {
    // 결제 결과(PAID, CANCELED). order가 받는다. key는 주문 id다.
    PAYMENT_RESULT,
}

// outbox의 한 건.
data class OutboxMessage(
    val id: OutboxId,
    val type: OutboxType,
    // 순서를 지킬 단위. 같은 key는 넣은 순서대로 전달한다.
    val key: String,
    // 전달할 본문(JSON).
    val payload: String,
    // 지금까지 전달을 시도한 횟수.
    val attempts: Int,
    val createdAt: Instant,
)

// 전달 시도 한 번의 결과.
enum class Delivery {
    // 전달했다.
    DELIVERED,

    // 받는 쪽이 4xx로 거절했다. 다시 시도하지 않는다.
    REJECTED,

    // 전달하지 못했다(연결 실패, 타임아웃, 5xx). 간격을 두고 다시 시도한다.
    POSTPONED,

    // 전달할 것이 없다. 다른 relay가 잡고 있는 경우도 여기에 든다.
    NOTHING,
}

// 다시 시도하기까지의 간격. 1초에서 시작해 실패할 때마다 두 배로 늘리고 5분을 넘지 않는다.
object OutboxBackoff {
    private val MAX: Duration = Duration.ofMinutes(5)

    // attempts는 이번 실패까지 포함한 시도 횟수다(1부터).
    fun after(attempts: Int): Duration {
        val seconds = 1L shl (attempts - 1).coerceIn(0, 20)
        return Duration.ofSeconds(seconds).coerceAtMost(MAX)
    }
}

// 결제 결과의 payload. order의 payment-result가 받는 본문과 같다.
fun paymentResultPayload(payment: Payment): String =
    """{"paymentId":"${payment.id.value}","outcome":"${payment.outcome().name}"}"""

// 받는 쪽이 4xx로 거절했다.
class OutboxRejectedException(val status: Int) : RuntimeException("OUTBOX_REJECTED")

// 전달하지 못했다(연결 실패, 타임아웃, 5xx).
class OutboxUnavailableException(cause: Throwable?) : RuntimeException("OUTBOX_UNAVAILABLE", cause)
