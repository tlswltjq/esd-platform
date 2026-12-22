package com.esd.payment.storage

import com.esd.payment.MySqlTestConfiguration
import com.esd.payment.api.FakeOrderConfiguration
import com.esd.payment.domain.AccountId
import com.esd.payment.domain.ActivePaymentExistsException
import com.esd.payment.domain.PaymentAppender
import com.esd.payment.domain.OrderId
import com.esd.payment.domain.PaymentId
import com.esd.payment.domain.PaymentMethod
import com.esd.payment.domain.PaymentStarter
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
    @param:Autowired private val paymentRepository: PaymentRepository,
    @param:Autowired private val paymentAppender: PaymentAppender,
    @param:Autowired private val paymentStarter: PaymentStarter,
    @param:Autowired private val walletJpaRepository: WalletJpaRepository,
    @param:Autowired private val walletRepository: WalletRepository,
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
        assertFalse(
            paymentJpaRepository.findStaleCandidates(Instant.parse("2020-01-02T00:00:00Z"), Instant.EPOCH, "", Limit.of(100))
                .any { it.paymentId == stale },
        )
    }

    @Test
    @DisplayName("오래된 결제의 앞 후보가 모두 잠겨 있어도 그 뒤의 결제를 잡는다")
    fun takesAStalePaymentBehindLockedCandidates() {
        // 다른 테스트가 남긴 PROCESSING 결제가 후보에 끼지 않게 정리한다.
        jdbcClient.sql("update payment set status = 'CANCELED' where status = 'PROCESSING'").update()
        val base = Instant.parse("2019-01-01T00:00:00Z")
        // 한 번에 읽는 후보(10개)보다 많이 잠근다. 만든 시각이 같은 것도 섞는다(id로 순서를 가른다).
        val locked = (1..11).map { n -> paymentId().also { insertPayment(it, "ord_" + suffix(), "usr_" + suffix(), base.plusSeconds((n / 2).toLong())) } }
        val free = paymentId().also { insertPayment(it, "ord_" + suffix(), "usr_" + suffix(), base.plusSeconds(60)) }
        val before = base.plusSeconds(3600)

        transactionTemplate.execute {
            locked.forEach { assertNotNull(paymentJpaRepository.findProcessingForUpdateSkipLocked(it)) }

            val other = CompletableFuture.supplyAsync { transactionTemplate.execute { paymentRepository.lockStale(before)?.id?.value } }
            assertEquals(free, other.get(5, TimeUnit.SECONDS))
        }
        (locked + free).forEach { cancel(it) }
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

    @Test
    @DisplayName("취소가 커밋되기를 함께 기다리던 결제 시작 둘은 오류 없이 끝나고 결제는 하나만 생긴다 (#518)")
    fun startsWaitingForCancelDoNotFail() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            // 둘이 deadlock이 되는 것은 매번이 아니라서 여러 번 돌린다.
            repeat(15) {
                val order = "ord_" + suffix()
                val account = "usr_" + suffix()
                val id = paymentId()
                insertPayment(id, order, account)
                val starts = transactionTemplate.execute {
                    // 취소가 유일 index의 항목을 바꾸고 아직 커밋하지 않았다.
                    cancel(id)
                    // 같은 계정이 같은 주문을 동시에 두 번 다시 요청한다. 둘 다 취소의 커밋을 기다린다.
                    val waiting = (1..2).map { pool.submit(Callable { paymentStarter.startIfAbsent(OrderId(order), AccountId(account)) }) }
                    Thread.sleep(300)
                    waiting
                }!!
                // deadlock으로 한쪽이 되돌려져도 예외로 끝나지 않는다. 못 만들었으면 null이고 다시 부르면 된다.
                val started = starts.map { it.get(10, TimeUnit.SECONDS) }
                val active = paymentJpaRepository.findActive(order, account)
                assertNotNull(active)
                assertTrue(started.all { it == null || it.id.value == active!!.paymentId }, started.toString())
            }
        } finally {
            pool.shutdown()
        }
    }

    @Test
    @DisplayName("결제 행을 잠근 채 취소하는 사이에 같은 주문의 결제 생성이 와도 deadlock이 나지 않는다")
    fun cancelDoesNotDeadlockWithDuplicateStart() {
        val order = "ord_" + suffix()
        val account = "usr_" + suffix()
        val id = paymentId()
        insertPayment(id, order, account)
        val pool = Executors.newSingleThreadExecutor()
        try {
            val duplicate = transactionTemplate.execute {
                // PaymentProcessor가 하는 순서다. 결제 행을 primary key로 잠그고, order의 답을 기다린 뒤, 취소로 바꾼다.
                assertNotNull(paymentRepository.lock(PaymentId(id)))
                // 그 사이에 같은 계정이 같은 주문을 다시 요청한다. 겹친 것을 알고 바로 돌아와야 한다.
                val start = pool.submit(Callable { insertPayment(paymentId(), order, account) })
                runCatching { start.get(1, TimeUnit.SECONDS) }
                // 취소는 유일 index의 항목을 바꾼다. 생성 쪽이 그 항목을 잠근 채 이 행을 기다리고 있으면 deadlock이다.
                cancel(id)
                start
            }!!
            assertEquals(0, duplicate.get(5, TimeUnit.SECONDS))
        } finally {
            pool.shutdown()
        }
        assertNull(paymentJpaRepository.findActive(order, account))
    }

    private fun suffix(): String = UUID.randomUUID().toString().replace("-", "").take(20)

    private fun paymentId(): String = "pay_" + UUID.randomUUID().toString().replace("-", "")

    // 만들었으면 1, 취소되지 않은 결제가 이미 있으면 0이다.
    private fun insertPayment(id: String, orderId: String, accountId: String, createdAt: Instant = at): Int =
        try {
            paymentAppender.append(PaymentId(id), OrderId(orderId), AccountId(accountId), PaymentMethod.WALLET, createdAt)
            1
        } catch (e: ActivePaymentExistsException) {
            0
        }

    // 만들었으면 1, 이미 있으면 0이다. main 코드처럼 transaction 밖에서 부른다(WalletOpener).
    private fun insertWallet(accountId: String): Int = if (walletRepository.appendIfAbsent(AccountId(accountId), at)) 1 else 0

    private fun cancel(paymentId: String) {
        jdbcClient.sql("update payment set status = 'CANCELED' where id = :id").param("id", paymentId).update()
    }
}
