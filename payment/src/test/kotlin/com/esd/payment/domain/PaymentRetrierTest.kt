package com.esd.payment.domain

import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class PaymentRetrierTest {
    private val paymentRetrier = PaymentRetrier()

    private val result = PayResult(
        Payment(
            id = PaymentId("pay_" + "1".repeat(32)),
            orderId = OrderId("ord_" + "1".repeat(32)),
            accountId = AccountId("usr_" + "1".repeat(32)),
            method = PaymentMethod.WALLET,
            amount = 1000,
            currency = "KRW",
            status = PaymentStatus.PAID,
            createdAt = Instant.EPOCH,
            paidAt = Instant.EPOCH,
        ),
        created = true,
    )

    @Test
    @DisplayName("결과가 나오면 다시 하지 않는다")
    fun returnsFirstResult() {
        var attempts = 0

        val returned = paymentRetrier.retryWhileCanceled {
            attempts++
            result
        }

        assertSame(result, returned)
        assertEquals(1, attempts)
    }

    @Test
    @DisplayName("엇갈린 시도는 다시 하고, 결과가 나온 시도에서 끝낸다")
    fun retriesCanceledAttempt() {
        var attempts = 0

        val returned = paymentRetrier.retryWhileCanceled {
            attempts++
            if (attempts < 3) null else result
        }

        assertSame(result, returned)
        assertEquals(3, attempts)
    }

    @Test
    @DisplayName("세 번 모두 엇갈리면 OrderUnavailableException이다")
    fun givesUpAfterThreeAttempts() {
        var attempts = 0

        assertThrows(OrderUnavailableException::class.java) {
            paymentRetrier.retryWhileCanceled {
                attempts++
                null
            }
        }
        assertEquals(3, attempts)
    }

    @Test
    @DisplayName("시도가 던진 예외는 그대로 나가고 다시 하지 않는다")
    fun doesNotRetryOnException() {
        var attempts = 0

        assertThrows(InsufficientBalanceException::class.java) {
            paymentRetrier.retryWhileCanceled {
                attempts++
                throw InsufficientBalanceException()
            }
        }
        assertEquals(1, attempts)
    }
}
