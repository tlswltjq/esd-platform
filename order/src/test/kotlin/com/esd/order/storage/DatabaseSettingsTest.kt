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
    @DisplayName("조건부 update가 0행이어도 그 주문 행의 잠금을 트랜잭션 끝까지 쥔다: 그동안 다른 트랜잭션은 그 주문을 바꾸지 못한다")
    fun conditionalUpdateKeepsTheRowLocked() {
        // OrderPaymentAdmitter는 조건부 update가 실패한 뒤 주문을 읽어 이유를 가른다.
        // 그 조회가 최신 값이려면 실패한 update 뒤에 다른 트랜잭션이 끼어들지 못해야 한다.
        val expiresAt = Instant.now().plusSeconds(600)
        insert("ord_lock", "buyer_lock", "request-lock", expiresAt)

        val other = transactionTemplate.execute {
            // 구매자가 달라 0행이다.
            assertEquals(0, orderJpaRepository.admitIfPending("ord_lock", "someone_else", "pay_first", Instant.now()))
            val other = CompletableFuture.supplyAsync {
                transactionTemplate.execute { orderJpaRepository.admitIfPending("ord_lock", "buyer_lock", "pay_second", Instant.now()) }
            }
            // 이 트랜잭션이 끝나기 전에는 다른 쪽의 update가 끝나지 않는다.
            Thread.sleep(500)
            assertFalse(other.isDone)
            other
        }!!

        assertEquals(1, other.get(5, TimeUnit.SECONDS))
        assertEquals("pay_second", jdbcClient.sql("select payment_id from orders where id = 'ord_lock'").query(String::class.java).single())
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
