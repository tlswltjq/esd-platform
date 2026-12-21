package com.esd.catalog.storage

import com.esd.catalog.MySqlTestConfiguration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

// MySQL을 쓰면서 정한 것(#492)이 실제 DB에서 지켜지는지 본다.
// 문자열 비교는 byte 그대로, 시각은 UTC, 격리 수준은 MySQL의 기본값이다. upsert는 버전이 뒤로 가지 않는다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest
class DatabaseSettingsTest(
    @param:Autowired private val productJpaRepository: ProductJpaRepository,
    @param:Autowired private val productReleaseJpaRepository: ProductReleaseJpaRepository,
    @param:Autowired private val jdbcClient: JdbcClient,
    @param:Autowired private val transactionTemplate: TransactionTemplate,
) {
    @BeforeEach
    fun reset() {
        productJpaRepository.deleteAll()
        productReleaseJpaRepository.deleteAll()
    }

    @Test
    @DisplayName("대소문자만 다른 상품 코드는 다른 상품이다")
    fun stringsCompareByBytes() {
        upsert("case-game", 1, "lower")
        upsert("CASE-GAME", 1, "upper")

        assertEquals("lower", productJpaRepository.findById("case-game").get().title)
        assertEquals("upper", productJpaRepository.findById("CASE-GAME").get().title)
        assertFalse(productJpaRepository.findById("Case-Game").isPresent)
    }

    @Test
    @DisplayName("시각은 microsecond까지 UTC로 저장되고 같은 값으로 읽힌다")
    fun instantsAreStoredInUtc() {
        val releasedAt = Instant.parse("2026-07-01T23:30:00.123456Z")
        upsert("utc-game", 1, "utc", releasedAt = releasedAt)

        val stored = jdbcClient.sql("select cast(released_at as char) from product where product_code = 'utc-game'")
            .query(String::class.java).single()
        assertEquals("2026-07-01 23:30:00.123456", stored)
        assertEquals(releasedAt, productJpaRepository.findById("utc-game").get().releasedAt)
    }

    @Test
    @DisplayName("격리 수준은 REPEATABLE READ다")
    fun isolationIsRepeatableRead() {
        assertEquals("REPEATABLE-READ", jdbcClient.sql("select @@transaction_isolation").query(String::class.java).single())
    }

    @Test
    @DisplayName("출시 이력은 넣었으면 1, 같은 id가 이미 있으면 0을 돌려주고 처음 것을 그대로 둔다")
    fun releaseInsertReturnsWhetherInserted() {
        val at = Instant.parse("2026-12-01T00:00:00Z")
        assertEquals(1, insertRelease(1, at))
        assertEquals(0, insertRelease(2, at))
        assertEquals(1, productReleaseJpaRepository.findById("rel-1").get().contentVersion)
    }

    @Test
    @DisplayName("upsert는 넣었으면 1, 더 높은 버전으로 바꿨으면 2, 같거나 낮은 버전이면 0을 돌려주고 내용을 그대로 둔다")
    fun upsertReturnsWhatHappened() {
        val first = Instant.parse("2026-12-01T00:00:00Z")
        val later = Instant.parse("2026-12-02T00:00:00Z")
        assertEquals(1, upsert("count-game", 2, "v2", releasedAt = first))
        assertEquals(0, upsert("count-game", 2, "v2 again", releasedAt = later))
        assertEquals(0, upsert("count-game", 1, "v1", releasedAt = later))
        assertEquals("v2", productJpaRepository.findById("count-game").get().title)

        assertEquals(2, upsert("count-game", 3, "v3", releasedAt = later))
        val product = productJpaRepository.findById("count-game").get()
        assertEquals(3, product.contentVersion)
        assertEquals("v3", product.title)
        // 처음 출시한 시각은 그대로고, 지금 내용을 출시한 시각만 바뀐다.
        assertEquals(first, product.firstReleasedAt)
        assertEquals(later, product.releasedAt)
    }

    @Test
    @DisplayName("다른 프로젝트의 출시는 버전이 높아도 상품을 바꾸지 않는다")
    fun upsertIgnoresAnotherProject() {
        assertEquals(1, upsert("owned-game", 1, "mine", projectId = "project-1"))
        assertEquals(0, upsert("owned-game", 9, "theirs", projectId = "project-2"))

        val product = productJpaRepository.findById("owned-game").get()
        assertEquals("project-1", product.projectId)
        assertEquals(1, product.contentVersion)
        assertEquals("mine", product.title)
    }

    @Test
    @DisplayName("같은 상품의 여러 버전이 동시에 들어와도 가장 높은 버전의 내용이 남는다")
    fun concurrentUpsertsKeepTheHighestVersion() {
        val pool = Executors.newFixedThreadPool(8)
        try {
            repeat(20) { round ->
                val code = "race-game-$round"
                val start = CountDownLatch(1)
                (1L..8L).shuffled().map { version ->
                    pool.submit(Callable {
                        start.await()
                        upsert(code, version, "v$version")
                    })
                }.also { start.countDown() }.forEach { it.get() }

                val product = productJpaRepository.findById(code).get()
                assertEquals(8, product.contentVersion)
                assertEquals("v8", product.title)
            }
        } finally {
            pool.shutdown()
        }
    }

    private fun upsert(
        code: String,
        version: Long,
        title: String,
        projectId: String = "project-1",
        releasedAt: Instant = Instant.parse("2026-12-01T00:00:00Z"),
    ): Int = transactionTemplate.execute {
        productJpaRepository.upsertIfNewer(
            productCode = code,
            projectId = projectId,
            ownerId = "owner-1",
            contentVersion = version,
            title = title,
            snapshot = "{}",
            releasedAt = releasedAt,
        )
    }!!

    // 수정 쿼리는 transaction 안에서만 실행된다. main 코드에서는 Business의 transaction이 감싼다.
    private fun insertRelease(version: Long, at: Instant): Int = transactionTemplate.execute {
        productReleaseJpaRepository.insertIfAbsent("rel-1", "project-1", "game", version, at)
    }!!
}
