package com.esd.payment.storage

import com.esd.payment.MySqlTestConfiguration
import com.esd.payment.api.FakeOrderConfiguration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.data.domain.Limit
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

// MySQL을 쓰면서 정한 것(#492)이 실제 DB에서 지켜지는지 본다.
// 문자열 비교는 byte 그대로, 시각은 UTC, 격리 수준은 MySQL의 기본값이다.
// "취소되지 않은 결제는 주문과 계정마다 하나"는 generated column(active)으로 건다.
@Tag("db")
@Import(MySqlTestConfiguration::class, FakeOrderConfiguration::class)
@SpringBootTest
class DatabaseSettingsTest(
    @param:Autowired private val paymentJpaRepository: PaymentJpaRepository,
    @param:Autowired private val walletJpaRepository: WalletJpaRepository,
    @param:Autowired private val jdbcClient: JdbcClient,
    @param:Autowired private val transactionTemplate: TransactionTemplate,
) {
    private val at = Instant.parse("2026-12-01T00:00:00Z")

    @Test
    @DisplayName("대소문자만 다른 계정 id는 다른 잔액이다")
    fun stringsCompareByBytes() {
        val lower = "usr_case_" + suffix()
        val upper = lower.uppercase()
        assertEquals(1, insertWallet(lower))
        assertEquals(1, insertWallet(upper))
        assertTrue(walletJpaRepository.findById(lower).isPresent)
        assertTrue(walletJpaRepository.findById(upper).isPresent)
        assertFalse(walletJpaRepository.findById(lower.replaceFirst("usr", "Usr")).isPresent)
    }

    @Test
    @DisplayName("시각은 microsecond까지 UTC로 저장되고 같은 값으로 읽힌다")
    fun instantsAreStoredInUtc() {
        val createdAt = Instant.parse("2026-07-01T23:30:00.123456Z")
        val id = paymentId()
        insertPayment(id, "ord_" + suffix(), "usr_" + suffix(), createdAt)

        val stored = jdbcClient.sql("select cast(created_at as char) from payment where id = :id").param("id", id)
            .query(String::class.java).single()
        assertEquals("2026-07-01 23:30:00.123456", stored)
        assertEquals(createdAt, paymentJpaRepository.findById(id).get().createdAt)
    }

    @Test
    @DisplayName("격리 수준은 REPEATABLE READ다")
    fun isolationIsRepeatableRead() {
        assertEquals("REPEATABLE-READ", jdbcClient.sql("select @@transaction_isolation").query(String::class.java).single())
    }

    @Test
    @DisplayName("잔액 행은 없으면 넣고 1, 있으면 그대로 두고 0을 돌려준다")
    fun walletInsertReturnsWhetherInserted() {
        val account = "usr_" + suffix()
        assertEquals(1, insertWallet(account))
        jdbcClient.sql("update wallet set balance = 500 where account_id = :id").param("id", account).update()
        assertEquals(0, insertWallet(account))
        assertEquals(500, walletJpaRepository.findById(account).get().balance)
    }

    @Test
    @DisplayName("취소되지 않은 결제는 주문과 계정마다 하나다. 취소된 결제는 여럿 남고, 취소되면 새 결제를 만들 수 있다")
    fun onlyOneActivePaymentPerOrderAndAccount() {
        val order = "ord_" + suffix()
        val account = "usr_" + suffix()
        val first = paymentId()
        assertEquals(1, insertPayment(first, order, account))
        assertEquals(0, insertPayment(paymentId(), order, account))
        // 다른 계정이 같은 주문 id로 만드는 결제는 막지 않는다(#463).
        assertEquals(1, insertPayment(paymentId(), order, "usr_" + suffix()))

        cancel(first)
        val second = paymentId()
        assertEquals(1, insertPayment(second, order, account))
        assertEquals(0, insertPayment(paymentId(), order, account))
        cancel(second)
        val third = paymentId()
        assertEquals(1, insertPayment(third, order, account))

        assertEquals(third, paymentJpaRepository.findActive(order, account)!!.paymentId)
        // PAID도 취소되지 않은 결제다.
        jdbcClient.sql("update payment set status = 'PAID', amount = 1000, currency = 'KRW', paid_at = created_at where id = :id")
            .param("id", third).update()
        assertEquals(0, insertPayment(paymentId(), order, account))
    }

    @Test
    @DisplayName("오래된 결제 하나를 잠그고 있어도 새 결제를 넣는 쪽은 기다리지 않고, 다른 쪽은 그 결제를 건너뛴다")
    fun lockingAStalePaymentDoesNotBlockInserts() {
        val stale = paymentId()
        insertPayment(stale, "ord_" + suffix(), "usr_" + suffix(), Instant.parse("2020-01-01T00:00:00Z"))

        transactionTemplate.execute {
            assertNotNull(paymentJpaRepository.findProcessingForUpdateSkipLocked(stale))

            // 다른 transaction. 잠근 결제보다 뒤에 만든 결제를 넣는다(같은 index의 뒤쪽). 기다리면 lock wait timeout으로 실패한다.
            val inserted = CompletableFuture.supplyAsync { insertPayment(paymentId(), "ord_" + suffix(), "usr_" + suffix()) }
            assertEquals(1, inserted.get(5, TimeUnit.SECONDS))
            // 다른 transaction이 같은 결제를 잠그려 하면 기다리지 않고 건너뛴다.
            val skipped = CompletableFuture.supplyAsync {
                transactionTemplate.execute { paymentJpaRepository.findProcessingForUpdateSkipLocked(stale)?.paymentId }
            }
            assertNull(skipped.get(5, TimeUnit.SECONDS))
        }

        // 그 사이 끝난 결제는 후보로 읽었더라도 잠글 때 걸러진다.
        cancel(stale)
        assertNull(transactionTemplate.execute { paymentJpaRepository.findProcessingForUpdateSkipLocked(stale) })
        assertFalse(paymentJpaRepository.findStaleIds(Instant.parse("2020-01-02T00:00:00Z"), Limit.of(10)).contains(stale))
    }

    @Test
    @DisplayName("여러 계정이 같은 주문과 서로 다른 주문에 동시에 결제를 만들어도 deadlock 없이 계정마다 하나씩 생긴다")
    fun concurrentStartsDoNotDeadlock() {
        val pool = Executors.newFixedThreadPool(8)
        try {
            repeat(10) {
                val sharedOrder = "ord_" + suffix()
                val accounts = (1..8).map { "usr_" + suffix() }
                val start = CountDownLatch(1)
                // 계정마다 두 번씩: 같은 주문에 두 요청, 그리고 자기만의 주문에 한 요청.
                val tasks = accounts.flatMap { account ->
                    listOf(
                        Callable { start.await(); insertPayment(paymentId(), sharedOrder, account) },
                        Callable { start.await(); insertPayment(paymentId(), sharedOrder, account) },
                        Callable { start.await(); insertPayment(paymentId(), "ord_" + suffix(), account) },
                    )
                }.shuffled().map { pool.submit(it) }
                start.countDown()
                // deadlock이나 lock wait timeout이면 여기서 예외가 난다.
                assertEquals(16, tasks.sumOf { it.get(20, TimeUnit.SECONDS) })
                accounts.forEach { assertNotNull(paymentJpaRepository.findActive(sharedOrder, it)) }
            }
        } finally {
            pool.shutdown()
        }
    }

    private fun suffix(): String = UUID.randomUUID().toString().replace("-", "").take(20)

    private fun paymentId(): String = "pay_" + UUID.randomUUID().toString().replace("-", "")

    // 수정 쿼리는 transaction 안에서만 실행된다. main 코드에서는 Implement의 transaction이 감싼다.
    private fun insertPayment(id: String, orderId: String, accountId: String, createdAt: Instant = at): Int =
        transactionTemplate.execute { paymentJpaRepository.insertIfAbsent(id, orderId, accountId, "WALLET", createdAt) }!!

    private fun insertWallet(accountId: String): Int = transactionTemplate.execute { walletJpaRepository.insertIfAbsent(accountId, at) }!!

    private fun cancel(paymentId: String) {
        jdbcClient.sql("update payment set status = 'CANCELED' where id = :id").param("id", paymentId).update()
    }
}
