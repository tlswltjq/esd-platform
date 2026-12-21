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

// 실제 포트에 서버를 띄우고 내부 토큰으로 상품을 조회한다. 상품은 studio 대신 출시 요청을 Kafka에 발행해 넣는다.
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
        // 목록의 순서와 끝을 보려면 다른 테스트가 넣은 상품이 없어야 한다.
        productJpaRepository.deleteAll()
    }

    @Test
    @DisplayName("목록은 상품 코드 순이고 스냅샷을 싣지 않는다")
    fun listsWithoutSnapshot() {
        val older = release("game.older", title = "먼저 게임")
        val newer = release("game.newer", title = "나중 게임")

        val response = get("/internal/products")

        assertEquals(200, response.statusCode(), response.body())
        val body = jsonMapper.readTree(response.body())
        assertEquals(listOf(newer, older), body["items"].toList().map { it["productCode"].asString() })
        assertEquals(20, body["size"].asInt())
        assertTrue(body["next"].isNull)
        val first = body["items"][0]
        assertEquals("나중 게임", first["title"].asString())
        assertEquals(3, first["contentVersion"].asLong())
        assertTrue(first.has("projectId") && first.has("ownerId") && first.has("firstReleasedAt") && first.has("releasedAt"))
        assertFalse(first.has("snapshot"), response.body())
    }

    @Test
    @DisplayName("목록은 상품 코드 순이다. 새 버전을 출시해도 자리가 바뀌지 않고 버전만 오른다")
    fun listsInProductCodeOrder() {
        val projectId = newId("prj")
        val second = release("game.second")
        val first = release("game.first", projectId = projectId)
        release("game.first", projectId = projectId, contentVersion = 4)

        val body = jsonMapper.readTree(get("/internal/products").body())

        assertEquals(listOf(first, second), body["items"].toList().map { it["productCode"].asString() })
        assertEquals(4, body["items"][0]["contentVersion"].asLong())
        assertTrue(body["next"].isNull)
    }

    @Test
    @DisplayName("next를 after에 넣어 이어 읽으면 겹치거나 빠지지 않는다. 마지막 페이지의 next는 null이다")
    fun pagesWithoutOverlap() {
        val codes = (1..5).map { release("game.p$it") }

        val pages = mutableListOf(jsonMapper.readTree(get("/internal/products?size=2").body()))
        while (!pages.last()["next"].isNull) {
            pages.add(jsonMapper.readTree(get("/internal/products?size=2&after=${pages.last()["next"].asString()}").body()))
        }

        assertEquals(listOf(2, 2, 1), pages.map { it["items"].size() })
        assertEquals(codes.sorted(), pages.flatMap { p -> p["items"].toList().map { it["productCode"].asString() } })
    }

    @Test
    @DisplayName("상품 수가 size와 같으면 그 페이지가 마지막이다. 읽는 도중 뒤에 출시된 상품은 다음 페이지에 나온다")
    fun lastPageAndLateRelease() {
        release("game.k1")
        release("game.k2")

        val first = jsonMapper.readTree(get("/internal/products?size=2").body())
        assertEquals(2, first["items"].size())
        assertTrue(first["next"].isNull)

        release("game.k3")
        val rest = jsonMapper.readTree(get("/internal/products?size=2&after=game.k2").body())
        assertEquals(listOf("game.k3"), rest["items"].toList().map { it["productCode"].asString() })
    }

    @Test
    @DisplayName("상품이 없으면 빈 목록이다")
    fun emptyList() {
        val body = jsonMapper.readTree(get("/internal/products").body())

        assertEquals(0, body["items"].size())
        assertTrue(body["next"].isNull)
    }

    @Test
    @DisplayName("size가 범위를 벗어나거나 after가 상품 코드보다 길면 400 CATALOG-006이다")
    fun rejectsInvalidPage() {
        listOf("size=0", "size=101", "after=" + "a".repeat(51)).forEach { query ->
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
    @DisplayName("키가 등록된 서비스면 store가 아니어도 조회한다")
    fun anyRegisteredServiceCanRead() {
        val token = InternalTokens.sign(issuer = "order", kid = InternalTokens.ORDER_KID, key = InternalTokens.ORDER_KEY)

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

    // 출시 요청을 발행해 상품을 넣고 상품 코드를 돌려준다.
    private fun release(
        productCode: String,
        projectId: String = newId("prj"),
        contentVersion: Long = 3,
        title: String = "게임 제목",
    ): String {
        Releases.publish(Releases.body(newId("rel"), productCode, projectId, contentVersion = contentVersion, title = title))
        assertTrue(productJpaRepository.existsById(productCode), productCode)
        return productCode
    }
}
