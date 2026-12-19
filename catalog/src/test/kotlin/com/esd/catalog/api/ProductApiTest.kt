package com.esd.catalog.api

import com.esd.catalog.PostgresTestConfiguration
import com.esd.catalog.storage.ProductJpaRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import tools.jackson.databind.json.JsonMapper

// 실제 포트에 서버를 띄우고 내부 토큰으로 상품을 조회한다. 상품은 출시 수신 API로 넣는다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProductApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val productJpaRepository: ProductJpaRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()
    private val jsonMapper = JsonMapper.builder().build()

    @BeforeEach
    fun clear() {
        // 목록의 순서와 전체 수를 보려면 다른 테스트가 넣은 상품이 없어야 한다.
        productJpaRepository.deleteAll()
    }

    @Test
    @DisplayName("목록은 최근 출시 순이고 스냅샷을 싣지 않는다")
    fun listsNewestFirst() {
        val older = release("game.older", title = "먼저 게임")
        val newer = release("game.newer", title = "나중 게임")

        val response = get("/internal/products")

        assertEquals(200, response.statusCode(), response.body())
        val body = jsonMapper.readTree(response.body())
        assertEquals(listOf(newer, older), body["items"].toList().map { it["productCode"].asString() })
        assertEquals(2, body["total"].asLong())
        assertEquals(0, body["page"].asInt())
        assertEquals(20, body["size"].asInt())
        val first = body["items"][0]
        assertEquals("나중 게임", first["title"].asString())
        assertEquals(3, first["contentVersion"].asLong())
        assertTrue(first.has("projectId") && first.has("ownerId") && first.has("firstReleasedAt") && first.has("releasedAt"))
        assertFalse(first.has("snapshot"), response.body())
    }

    @Test
    @DisplayName("새 버전을 출시한 상품은 목록의 앞으로 온다")
    fun rereleasedProductComesFirst() {
        val projectId = newId("prj")
        val first = release("game.first", projectId = projectId)
        val second = release("game.second")
        release("game.first", projectId = projectId, contentVersion = 4)

        val body = jsonMapper.readTree(get("/internal/products").body())

        assertEquals(listOf(first, second), body["items"].toList().map { it["productCode"].asString() })
        assertEquals(2, body["total"].asLong())
    }

    @Test
    @DisplayName("목록은 페이지로 나뉘고 페이지 사이에 겹치거나 빠지지 않는다")
    fun pagesWithoutOverlap() {
        val codes = (1..5).map { release("game.p$it") }

        val pages = (0..2).map { jsonMapper.readTree(get("/internal/products?page=$it&size=2").body()) }

        assertEquals(listOf(2, 2, 1), pages.map { it["items"].size() })
        assertEquals(codes.sorted(), pages.flatMap { p -> p["items"].toList().map { it["productCode"].asString() } }.sorted())
        pages.forEach { assertEquals(5, it["total"].asLong()) }
        assertEquals(0, jsonMapper.readTree(get("/internal/products?page=3&size=2").body())["items"].size())
    }

    @Test
    @DisplayName("상품이 없으면 빈 목록이다")
    fun emptyList() {
        val body = jsonMapper.readTree(get("/internal/products").body())

        assertEquals(0, body["items"].size())
        assertEquals(0, body["total"].asLong())
    }

    @Test
    @DisplayName("page나 size가 범위를 벗어나면 400 CATALOG-006이다")
    fun rejectsInvalidPage() {
        listOf("page=-1", "page=10001", "size=0", "size=101").forEach { query ->
            val response = get("/internal/products?$query")

            assertEquals(400, response.statusCode(), query)
            assertTrue(response.body().contains("\"code\":\"CATALOG-006\""), response.body())
        }
    }

    @Test
    @DisplayName("상세는 지금 출시된 스냅샷을 싣는다")
    fun detailCarriesSnapshot() {
        val projectId = newId("prj")
        release("game.detail", projectId = projectId, title = "처음 제목")
        release("game.detail", projectId = projectId, contentVersion = 4, title = "바뀐 제목")

        val response = get("/internal/products/game.detail")

        assertEquals(200, response.statusCode(), response.body())
        val body = jsonMapper.readTree(response.body())
        assertEquals("game.detail", body["productCode"].asString())
        assertEquals(projectId, body["projectId"].asString())
        assertEquals(4, body["contentVersion"].asLong())
        assertEquals("바뀐 제목", body["title"].asString())
        val snapshot = body["snapshot"]
        assertEquals("바뀐 제목", snapshot["title"].asString())
        assertEquals(12000, snapshot["price"].asLong())
        assertEquals(listOf("ACTION", "PUZZLE"), snapshot["genres"].toList().map { it.asString() })
        assertTrue(snapshot["videoUrl"].isNull, response.body())
    }

    @Test
    @DisplayName("없는 상품 코드면 404 CATALOG-005다")
    fun unknownProductIsNotFound() {
        val response = get("/internal/products/game.nope")

        assertEquals(404, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"code\":\"CATALOG-005\""), response.body())
        assertFalse(response.body().contains("game.nope"), response.body())
    }

    @Test
    @DisplayName("키가 등록된 서비스면 studio가 아니어도 조회한다")
    fun anyRegisteredServiceCanRead() {
        val token = InternalTokens.sign(issuer = "review", kid = InternalTokens.REVIEW_KID, key = InternalTokens.REVIEW_KEY)

        assertEquals(200, get("/internal/products", token).statusCode())
    }

    @Test
    @DisplayName("내부 토큰이 없거나 확인에 실패하면 401 CATALOG-001이다")
    fun rejectsUnauthenticated() {
        release("game.secret")
        val tokens = listOf(null, "not-a-jwt", InternalTokens.sign(audience = listOf("review")))
        tokens.forEach { token ->
            listOf("/internal/products", "/internal/products/game.secret").forEach { path ->
                val response = get(path, token)

                assertEquals(401, response.statusCode(), path)
                assertTrue(response.body().contains("\"code\":\"CATALOG-001\""), response.body())
            }
        }
    }

    private fun get(path: String, token: String? = InternalTokens.sign()): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path")).GET()
        if (token != null) {
            builder.header("X-Internal-Token", token)
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun newId(prefix: String): String = prefix + "_" + UUID.randomUUID().toString().replace("-", "")

    // 출시 수신 API로 상품을 넣고 상품 코드를 돌려준다.
    private fun release(
        productCode: String,
        projectId: String = newId("prj"),
        contentVersion: Long = 3,
        title: String = "게임 제목",
    ): String {
        val body = """
            {
              "releaseRequestId": "${newId("rel")}",
              "snapshot": {
                "projectId": "$projectId",
                "productCode": "$productCode",
                "ownerId": "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "contentVersion": $contentVersion,
                "title": "$title",
                "shortDescription": "짧은 소개",
                "thumbnailUrl": "https://example.com/thumb.png",
                "videoUrl": null,
                "content": "본문",
                "price": 12000,
                "currency": "KRW",
                "genres": ["ACTION", "PUZZLE"],
                "buildId": "${newId("bld")}",
                "buildVersion": "1.0.0",
                "buildFileName": "game.zip",
                "buildFileSize": 1024,
                "buildChecksum": "${"a".repeat(64)}"
              }
            }
        """.trimIndent()
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/internal/releases"))
            .header("Content-Type", "application/json")
            .header("X-Internal-Token", InternalTokens.sign())
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        assertEquals(201, response.statusCode(), response.body())
        return productCode
    }
}
