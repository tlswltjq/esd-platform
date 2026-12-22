package com.esd.order.storage

import com.esd.order.MySqlTestConfiguration
import com.esd.order.api.FakeCatalogConfiguration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

// MySQL을 쓰면서 정한 것(#492)이 실제 DB에서 지켜지는지 본다.
// 문자열 비교는 byte 그대로, 시각은 UTC, 격리 수준은 MySQL의 기본값이다.
@Tag("db")
@Import(MySqlTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest
class DatabaseSettingsTest(
    @param:Autowired private val orderJpaRepository: OrderJpaRepository,
    @param:Autowired private val jdbcClient: JdbcClient,
    @param:Autowired private val transactionTemplate: TransactionTemplate,
) {
    @Test
    @DisplayName("대소문자만 다른 멱등 키는 다른 주문이다")
    fun stringsCompareByBytes() {
        insert("ord_case_lower", "buyer_case", "request-a")
        insert("ord_case_upper", "buyer_case", "REQUEST-A")

        assertEquals("ord_case_lower", orderJpaRepository.findByBuyerIdAndRequestId("buyer_case", "request-a")!!.orderId)
        assertEquals("ord_case_upper", orderJpaRepository.findByBuyerIdAndRequestId("buyer_case", "REQUEST-A")!!.orderId)
        assertNull(orderJpaRepository.findByBuyerIdAndRequestId("buyer_case", "Request-A"))
    }

    @Test
    @DisplayName("시각은 microsecond까지 UTC로 저장되고 같은 값으로 읽힌다")
    fun instantsAreStoredInUtc() {
        val expiresAt = Instant.parse("2026-07-01T23:30:00.123456Z")
        insert("ord_utc", "buyer_utc", "request-utc", expiresAt)

        val stored = jdbcClient.sql("select cast(expires_at as char) from orders where id = 'ord_utc'").query(String::class.java).single()
        assertEquals("2026-07-01 23:30:00.123456", stored)
        assertEquals(expiresAt, orderJpaRepository.findById("ord_utc").get().expiresAt)
    }

    @Test
    @DisplayName("격리 수준은 REPEATABLE READ다")
    fun isolationIsRepeatableRead() {
        assertEquals("REPEATABLE-READ", jdbcClient.sql("select @@transaction_isolation").query(String::class.java).single())
    }

    @Test
    @DisplayName("주문을 잠그고 읽으면 트랜잭션이 끝날 때까지 다른 트랜잭션의 잠금 조회는 기다리고, 끝난 뒤의 값을 읽는다")
    fun lockedOrderMakesOthersWait() {
        // OrderPaymentAdmitter와 OrderPaymentResultApplier는 주문을 잠그고 읽은 값으로 판단한다.
        // 그 판단이 맞으려면 잠근 동안 다른 트랜잭션이 그 주문을 읽어 판단하거나 바꾸지 못해야 한다.
        insert("ord_lock", "buyer_lock", "request-lock", Instant.now().plusSeconds(600))
        val other = transactionTemplate.execute {
            val locked = orderJpaRepository.findForUpdate("ord_lock")!!
            val other = CompletableFuture.supplyAsync {
                transactionTemplate.execute { orderJpaRepository.findForUpdate("ord_lock")!!.status }
            }
            // 이 트랜잭션이 끝나기 전에는 다른 쪽의 잠금 조회가 끝나지 않는다.
            Thread.sleep(500)
            assertFalse(other.isDone)
            locked.status = "PAYMENT_PROCESSING"
            locked.paymentId = "pay_lock"
            other
        }!!
        assertEquals("PAYMENT_PROCESSING", other.get(5, TimeUnit.SECONDS))
    }

    private fun insert(id: String, buyerId: String, requestId: String, expiresAt: Instant = Instant.parse("2026-12-01T00:30:00Z")) {
        jdbcClient.sql(
            """
            insert into orders (id, buyer_id, request_id, product_code, title, content_version, amount, currency, status, created_at, expires_at)
            values (:id, :buyerId, :requestId, 'game', 'title', 1, 1000, 'KRW', 'PENDING', :createdAt, :expiresAt)
            """,
        )
            .param("id", id).param("buyerId", buyerId).param("requestId", requestId)
            .param("createdAt", java.sql.Timestamp.from(Instant.parse("2026-12-01T00:00:00Z")))
            .param("expiresAt", java.sql.Timestamp.from(expiresAt))
            .update()
    }
}
