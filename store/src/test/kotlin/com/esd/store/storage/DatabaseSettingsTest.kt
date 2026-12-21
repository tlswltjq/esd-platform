package com.esd.store.storage

import com.esd.store.FakeCatalogConfiguration
import com.esd.store.MySqlTestConfiguration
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

// MySQL을 쓰면서 정한 것(#492)이 실제 DB에서 지켜지는지 본다.
// 문자열 비교는 byte 그대로, 시각은 UTC, 격리 수준은 MySQL의 기본값이다. upsert는 버전이 뒤로 가지 않는다.
@Tag("db")
@Import(MySqlTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest
class DatabaseSettingsTest(
    @param:Autowired private val productJpaRepository: ProductJpaRepository,
    @param:Autowired private val jdbcClient: JdbcClient,
) {
    @BeforeEach
    fun reset() {
        productJpaRepository.deleteAll()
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
        upsert("utc-game", 1, "utc", releasedAt)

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
    @DisplayName("upsert는 넣었으면 1, 더 높은 버전으로 바꿨으면 2, 같거나 낮은 버전이면 0을 돌려주고 내용을 그대로 둔다")
    fun upsertReturnsWhatHappened() {
        assertEquals(1, upsert("count-game", 2, "v2"))
        assertEquals(0, upsert("count-game", 2, "v2 again"))
        assertEquals(0, upsert("count-game", 1, "v1"))
        assertEquals("v2", productJpaRepository.findById("count-game").get().title)

        assertEquals(2, upsert("count-game", 3, "v3"))
        val product = productJpaRepository.findById("count-game").get()
        assertEquals(3, product.contentVersion)
        assertEquals("v3", product.title)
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

    private fun upsert(code: String, version: Long, title: String, releasedAt: Instant = Instant.parse("2026-12-01T00:00:00Z")): Int =
        productJpaRepository.upsertIfNewer(
            productCode = code,
            contentVersion = version,
            title = title,
            shortDescription = "short",
            thumbnailUrl = null,
            videoUrl = null,
            content = "content",
            price = 1000,
            currency = "KRW",
            genres = "ACTION",
            buildVersion = "1.0.0",
            firstReleasedAt = releasedAt,
            releasedAt = releasedAt,
            syncedAt = releasedAt,
        )
}
