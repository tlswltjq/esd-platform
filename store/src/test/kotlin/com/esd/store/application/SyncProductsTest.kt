package com.esd.store.application

import com.esd.store.FakeCatalog
import com.esd.store.FakeCatalogConfiguration
import com.esd.store.PostgresTestConfiguration
import com.esd.store.domain.CatalogUnavailableException
import com.esd.store.domain.SyncResult
import com.esd.store.storage.ProductJpaRepository
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.time.Instant
import java.util.Base64
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import

// 동기화 한 회차를 직접 호출한다. catalog 자리에는 가짜 서버(FakeCatalog)를 세운다. 페이지 크기는 2다(테스트 설정).
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest
class SyncProductsTest(
    @param:Autowired private val syncProducts: SyncProducts,
    @param:Autowired private val productJpaRepository: ProductJpaRepository,
) {
    @BeforeEach
    fun reset() {
        FakeCatalog.reset()
        productJpaRepository.deleteAll()
    }

    @Test
    @DisplayName("사본이 없으면 catalog의 모든 상품을 페이지를 넘겨 가며 옮긴다")
    fun copiesAllProductsAcrossPages() {
        FakeCatalog.put(
            FakeCatalog.Product("game-a", 3, releasedAt = "2026-12-05T00:00:00Z"),
            FakeCatalog.Product("game-b", 4, releasedAt = "2026-12-04T00:00:00Z"),
            FakeCatalog.Product("game-c", 5, releasedAt = "2026-12-03T00:00:00Z"),
            FakeCatalog.Product("game-d", 6, releasedAt = "2026-12-02T00:00:00Z"),
            FakeCatalog.Product("game-e", 7, releasedAt = "2026-12-01T00:00:00Z"),
        )

        val result = syncProducts.execute()

        assertEquals(SyncResult(scanned = 5, applied = 5), result)
        assertEquals(listOf("game-a", "game-b", "game-c", "game-d", "game-e"), productJpaRepository.findAll().map { it.productCode }.sorted())
        assertEquals(listOf("after=&size=2", "after=game-b&size=2", "after=game-d&size=2"), FakeCatalog.listRequests().map { it.query })
    }

    @Test
    @DisplayName("상품 수가 페이지 크기의 배수면 마지막 페이지에서 끝내고, 하나 더 많으면 한 페이지를 더 읽어 모두 옮긴다. 다시 실행하면 반영할 것이 없다")
    fun readsUntilCatalogSaysNoMore() {
        FakeCatalog.put(*(1..4).map { FakeCatalog.Product("game-$it", 3) }.toTypedArray())

        assertEquals(SyncResult(scanned = 4, applied = 4), syncProducts.execute())
        assertEquals(2, FakeCatalog.listRequests().size)

        FakeCatalog.put(FakeCatalog.Product("game-5", 3))
        FakeCatalog.received.clear()

        assertEquals(SyncResult(scanned = 5, applied = 1), syncProducts.execute())
        assertEquals(3, FakeCatalog.listRequests().size)
        assertEquals(5, productJpaRepository.count())

        assertEquals(SyncResult(scanned = 5, applied = 0), syncProducts.execute())
    }

    @Test
    @DisplayName("사본에는 catalog의 공개 값만 옮긴다")
    fun copiesPublicFields() {
        FakeCatalog.put(
            FakeCatalog.Product(
                "game-a", 3, title = "내 게임", price = 15000, genres = listOf("ACTION", "RPG"), thumbnailUrl = null,
                firstReleasedAt = "2026-12-01T01:02:03.123456Z", releasedAt = "2026-12-10T04:05:06.654321Z",
            ),
        )
        val before = Instant.now()

        syncProducts.execute()

        val copy = productJpaRepository.findById("game-a").orElseThrow()
        assertEquals(3, copy.contentVersion)
        assertEquals("내 게임", copy.title)
        assertEquals("짧은 소개", copy.shortDescription)
        assertNull(copy.thumbnailUrl)
        assertNull(copy.videoUrl)
        assertEquals("본문", copy.content)
        assertEquals(15000, copy.price)
        assertEquals("KRW", copy.currency)
        assertEquals("ACTION,RPG", copy.genres)
        assertEquals("1.0.0", copy.buildVersion)
        assertEquals(Instant.parse("2026-12-01T01:02:03.123456Z"), copy.firstReleasedAt)
        assertEquals(Instant.parse("2026-12-10T04:05:06.654321Z"), copy.releasedAt)
        assertFalse(copy.syncedAt.isBefore(before.minusSeconds(1)))
    }

    @Test
    @DisplayName("버전이 같은 상품은 상세를 조회하지 않는다. 버전이 오른 상품만 받아 교체한다")
    fun fetchesOnlyNewerVersions() {
        FakeCatalog.put(FakeCatalog.Product("game-a", 3), FakeCatalog.Product("game-b", 3, title = "이전 제목"))
        syncProducts.execute()
        FakeCatalog.received.clear()

        assertEquals(SyncResult(scanned = 2, applied = 0), syncProducts.execute())
        assertTrue(FakeCatalog.detailRequests().isEmpty(), FakeCatalog.detailRequests().toString())

        FakeCatalog.put(FakeCatalog.Product("game-b", 4, title = "고친 제목", price = 9000))
        FakeCatalog.received.clear()

        assertEquals(SyncResult(scanned = 2, applied = 1), syncProducts.execute())
        assertEquals(listOf("/internal/products/game-b"), FakeCatalog.detailRequests())
        val copy = productJpaRepository.findById("game-b").orElseThrow()
        assertEquals(4, copy.contentVersion)
        assertEquals("고친 제목", copy.title)
        assertEquals(9000, copy.price)
        assertEquals(3, productJpaRepository.findById("game-a").orElseThrow().contentVersion)
    }

    @Test
    @DisplayName("catalog의 버전이 사본보다 낮으면 사본을 그대로 둔다")
    fun keepsCopyWhenCatalogIsOlder() {
        FakeCatalog.put(FakeCatalog.Product("game-a", 5, title = "버전 5"))
        syncProducts.execute()
        FakeCatalog.put(FakeCatalog.Product("game-a", 4, title = "버전 4"))
        FakeCatalog.received.clear()

        assertEquals(SyncResult(scanned = 1, applied = 0), syncProducts.execute())

        assertTrue(FakeCatalog.detailRequests().isEmpty())
        val copy = productJpaRepository.findById("game-a").orElseThrow()
        assertEquals(5, copy.contentVersion)
        assertEquals("버전 5", copy.title)
    }

    @Test
    @DisplayName("목록과 상세 사이에 버전이 내려간 상세를 받아도 사본은 뒤로 가지 않는다")
    fun upsertNeverGoesBackwards() {
        FakeCatalog.put(FakeCatalog.Product("game-a", 5, title = "버전 5"))
        syncProducts.execute()
        // 목록은 6이라고 하지만 상세는 4를 준다.
        FakeCatalog.put(FakeCatalog.Product("game-a", 6))
        FakeCatalog.detailBody = """{"productCode":"game-a","contentVersion":4,"firstReleasedAt":"2026-12-01T00:00:00Z","releasedAt":"2026-12-02T00:00:00Z",""" +
            """"snapshot":{"title":"버전 4","shortDescription":"","thumbnailUrl":null,"videoUrl":null,"content":"","price":1,"currency":"KRW","genres":[],"buildVersion":"0.9"}}"""

        assertEquals(SyncResult(scanned = 1, applied = 0), syncProducts.execute())

        assertEquals("버전 5", productJpaRepository.findById("game-a").orElseThrow().title)
    }

    @Test
    @DisplayName("상세가 404인 상품은 건너뛰고 나머지를 옮긴다")
    fun skipsProductMissingInCatalog() {
        FakeCatalog.put(FakeCatalog.Product("game-a", 3), FakeCatalog.Product("game-b", 3), FakeCatalog.Product("game-c", 3))
        FakeCatalog.missingDetails.add("game-b")

        assertEquals(SyncResult(scanned = 3, applied = 2), syncProducts.execute())

        assertEquals(listOf("game-a", "game-c"), productJpaRepository.findAll().map { it.productCode }.sorted())
    }

    @Test
    @DisplayName("catalog가 비어 있으면 아무것도 하지 않는다")
    fun emptyCatalog() {
        assertEquals(SyncResult(scanned = 0, applied = 0), syncProducts.execute())
        assertEquals(1, FakeCatalog.listRequests().size)
    }

    @Test
    @DisplayName("catalog가 거절하거나 응답을 읽지 못하면 회차를 중단하고 사본은 그대로 둔다. 복구되면 다음 회차가 맞춘다")
    fun abortsWhenCatalogFails() {
        FakeCatalog.put(FakeCatalog.Product("game-a", 3, title = "버전 3"))
        syncProducts.execute()
        FakeCatalog.put(FakeCatalog.Product("game-a", 4, title = "버전 4"))

        listOf(500, 503, 401, 403, 400).forEach { status ->
            FakeCatalog.failWith = status
            assertThrows(CatalogUnavailableException::class.java, { syncProducts.execute() }, "catalog의 응답: $status")
        }
        FakeCatalog.failWith = 0
        listOf("not-json", "{}", """{"productCode":"game-a","contentVersion":4}""").forEach { body ->
            FakeCatalog.detailBody = body
            assertThrows(CatalogUnavailableException::class.java, { syncProducts.execute() }, "상세 본문: $body")
        }
        assertEquals("버전 3", productJpaRepository.findById("game-a").orElseThrow().title)

        FakeCatalog.detailBody = null
        assertEquals(SyncResult(scanned = 1, applied = 1), syncProducts.execute())
        assertEquals("버전 4", productJpaRepository.findById("game-a").orElseThrow().title)
    }

    @Test
    @DisplayName("catalog에 보내는 내부 토큰은 store가 자기 키로 서명한 서비스 토큰이다")
    fun signsServiceToken() {
        FakeCatalog.put(FakeCatalog.Product("game-a", 3))

        syncProducts.execute()

        assertEquals(2, FakeCatalog.received.size)
        FakeCatalog.received.forEach { request ->
            assertEquals("GET", request.method)
            val jwt = SignedJWT.parse(request.token)
            assertEquals(JWSAlgorithm.HS256, jwt.header.algorithm)
            assertEquals("store-test-key", jwt.header.keyID)
            assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode("c3RvcmUtdG8tY2F0YWxvZy10ZXN0LWtleS0zMi1ieXRlcw=="))))
            assertEquals("store", jwt.jwtClaimsSet.issuer)
            assertEquals(listOf("catalog"), jwt.jwtClaimsSet.audience)
            assertNull(jwt.jwtClaimsSet.subject)
        }
    }
}
