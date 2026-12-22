package com.esd.review.storage

import com.esd.outbox.OutboxInstantDeliverer
import com.esd.outbox.OutboxStore
import com.esd.review.MySqlTestConfiguration
import com.esd.review.api.FakeStudio
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

// outbox의 잠금이 MySQL(REPEATABLE READ)에서 한 행에만 걸리는지 본다(#503).
// relay는 발행하는 동안(broker의 답을 기다리는 최대 5초) 행의 잠금을 쥔다. 그동안 업무 트랜잭션의 insert와 다른 relay가 막히면 안 된다.
// 발행은 하지 않는다. 잠그는 쪽(OutboxStore)만 직접 호출하고, 즉시 전달은 실패하게 해 둔다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest
class OutboxLockingTest(
    @param:Autowired private val outboxStore: OutboxStore,
    @param:Autowired private val outboxInstantDeliverer: OutboxInstantDeliverer,
    @param:Autowired private val transactionTemplate: TransactionTemplate,
    @param:Autowired private val jdbcClient: JdbcClient,
) {
    // 즉시 전달이 실패하면 다음 시도 시각이 뒤로 밀린다. 그 뒤의 시각으로 찾는다.
    private val later: Instant = Instant.now().plusSeconds(3600)

    @BeforeEach
    fun setUp() {
        FakeStudio.reset()
        FakeStudio.failPublish = true
        jdbcClient.sql("delete from outbox").update()
    }

    @AfterEach
    fun tearDown() {
        assertTrue(outboxInstantDeliverer.awaitIdle(Duration.ofSeconds(10)))
        jdbcClient.sql("delete from outbox").update()
        FakeStudio.reset()
    }

    @Test
    @DisplayName("한 행을 잠그고 있는 동안에도 새 행을 넣을 수 있고, 다른 relay는 다음 행을 잡는다")
    fun lockingOneRowBlocksNothingElse() {
        val first = append("key-a")
        val second = append("key-b")
        val pool = Executors.newFixedThreadPool(3)
        try {
            transactionTemplate.execute {
                assertEquals(first, outboxStore.lockNextDue(later)!!.id)

                // 같은 key와 다른 key의 insert가 기다리지 않는다.
                val sameKey = pool.submit(Callable { append("key-a") })
                val otherKey = pool.submit(Callable { append("key-c") })
                assertNotNull(sameKey.get(3, TimeUnit.SECONDS))
                assertNotNull(otherKey.get(3, TimeUnit.SECONDS))

                // 다른 relay는 잠긴 행을 건너뛰고 다음 행을 잡는다.
                val other = pool.submit(Callable { transactionTemplate.execute { outboxStore.lockNextDue(later)?.id } })
                assertEquals(second, other.get(3, TimeUnit.SECONDS))
            }
        } finally {
            pool.shutdown()
        }
    }

    @Test
    @DisplayName("같은 key의 앞선 행이 잠겨 있으면(발행 중) 그 key의 다음 행은 잡지 않는다")
    fun keepsOrderWithinAKey() {
        val first = append("key-order")
        append("key-order")
        val pool = Executors.newSingleThreadExecutor()
        try {
            transactionTemplate.execute {
                assertEquals(first, outboxStore.lockNextDue(later)!!.id)

                val other = pool.submit(Callable { transactionTemplate.execute { outboxStore.lockNextDue(later)?.id } })
                assertNull(other.get(3, TimeUnit.SECONDS))
                val instant = pool.submit(Callable { transactionTemplate.execute { outboxStore.lockNextOfKey("key-order")?.id } })
                assertNull(instant.get(3, TimeUnit.SECONDS))
            }
        } finally {
            pool.shutdown()
        }
    }

    @Test
    @DisplayName("relay 넷이 함께 돌아도 행마다 한 번씩만 잡고, deadlock 없이 모두 끝난다. 그동안 넣는 쪽도 막히지 않는다")
    fun concurrentRelaysTakeEachRowOnce() {
        val ids = (1..40).map { append("key-$it") }
        val pool = Executors.newFixedThreadPool(5)
        try {
            val start = CountDownLatch(1)
            val relays = (1..4).map {
                pool.submit(Callable {
                    start.await()
                    val taken = mutableListOf<String>()
                    while (true) {
                        val id = transactionTemplate.execute {
                            outboxStore.lockNextDue(later)?.also {
                                // 발행하는 동안 잠금을 쥔다.
                                Thread.sleep(5)
                                outboxStore.markPublished(it.id, Instant.now())
                            }?.id
                        } ?: break
                        taken.add(id)
                    }
                    taken
                })
            }
            val appender = pool.submit(Callable {
                start.await()
                (1..20).map { append("late-key-$it") }
            })
            start.countDown()

            val taken = relays.flatMap { it.get(30, TimeUnit.SECONDS) }
            val late = appender.get(30, TimeUnit.SECONDS)
            assertEquals(taken.size, taken.toSet().size, "같은 행을 두 번 잡았다")
            assertTrue(taken.containsAll(ids))
            assertEquals(20, late.size)
        } finally {
            pool.shutdown()
        }
    }

    @Test
    @DisplayName("다른 쪽이 먼저 발행한 후보는 잡지 않는다")
    fun skipsRowsPublishedMeanwhile() {
        val first = append("key-published")
        transactionTemplate.execute { outboxStore.markPublished(first, Instant.now()) }

        assertNull(transactionTemplate.execute { outboxStore.lockNextOfKey("key-published") })
        assertNotEquals(first, transactionTemplate.execute { outboxStore.lockNextDue(later)?.id })
    }

    @Test
    @DisplayName("앞의 후보가 모두 잠겨 있어도 그 뒤의 행을 잡는다")
    fun takesARowBehindLockedCandidates() {
        // 한 번에 읽는 후보(10개)보다 많이 잠근다.
        val lockedIds = (1..11).map { append("key-locked-$it") }
        val free = append("key-free")
        val pool = Executors.newSingleThreadExecutor()
        try {
            transactionTemplate.execute {
                lockedIds.forEach { jdbcClient.sql("select id from outbox where id = :id for update").param("id", it).query(String::class.java).single() }

                val other = pool.submit(Callable { transactionTemplate.execute { outboxStore.lockNextDue(later)?.id } })
                assertEquals(free, other.get(3, TimeUnit.SECONDS))
            }
        } finally {
            pool.shutdown()
        }
    }

    @Test
    @DisplayName("relay 여럿이 함께 돌 때, 한쪽이 발행에 실패해 미룬 행을 다른 쪽이 시각이 되기 전에 다시 잡지 않는다")
    fun honoursBackoffSetByAnotherRelay() {
        val ids = (1..150).map { append("key-backoff-$it") }
        val pool = Executors.newFixedThreadPool(4)
        try {
            val start = CountDownLatch(1)
            val relays = (1..4).map {
                pool.submit(Callable {
                    start.await()
                    while (true) {
                        // 발행에 실패한 것처럼 다음 시도 시각을 later보다 뒤로 미룬다. 그 뒤로는 later 기준으로 시각이 된 행이 아니다.
                        transactionTemplate.execute {
                            outboxStore.lockNextDue(later)?.also { outboxStore.postpone(it.id, later.plusSeconds(3600)) }?.id
                        } ?: break
                    }
                })
            }
            start.countDown()
            relays.forEach { it.get(60, TimeUnit.SECONDS) }

            // append 때의 즉시 전달이 한 번, relay가 한 번이다. 미룬 행을 다시 잡았으면 3 이상이다.
            val attempts = ids.associateWith { id -> outboxStore.findByKey(keyOf(id)).single().attempts }
            assertEquals(emptyMap<String, Int>(), attempts.filterValues { it != 2 })
        } finally {
            pool.shutdown()
        }
    }

    private fun keyOf(id: String): String =
        jdbcClient.sql("select message_key from outbox where id = :id").param("id", id).query(String::class.java).single()

    // 업무 트랜잭션처럼 한 트랜잭션에서 넣는다. 즉시 전달이 끝날 때까지 기다린다(실패해 다음 시도 시각만 밀린다).
    private fun append(key: String): String {
        val id = transactionTemplate.execute {
            outboxStore.append("REVIEW_RESULT", key, """{"id":"${UUID.randomUUID()}"}""", Instant.now())
        }!!
        assertTrue(outboxInstantDeliverer.awaitIdle(Duration.ofSeconds(10)))
        return id
    }
}
