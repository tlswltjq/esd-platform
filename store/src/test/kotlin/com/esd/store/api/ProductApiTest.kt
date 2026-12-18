package com.esd.store.api

import com.esd.store.PostgresTestConfiguration
import com.esd.store.storage.StoreProductRepository
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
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

// 실제 포트에 서버를 띄우고 HTTP로 조회한다. 사본은 테스트가 직접 넣는다. 주기 동기화는 꺼져 있다(테스트 설정).
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProductApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val storeProductRepository: StoreProductRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @BeforeEach
    fun reset() {
        storeProductRepository.deleteAll()
    }

    @Test
    @DisplayName("목록은 인증 없이 조회되고 기본은 최초 출시 시각의 내림차순, 20개다. 본문과 내부 값은 싣지 않는다")
    fun listsNewestFirstWithoutAuthentication() {
        put("game-old", firstReleasedAt = "2026-12-01T00:00:00Z")
        put("game-new", firstReleasedAt = "2026-12-03T00:00:00Z", thumbnailUrl = null)
        put("game-mid", firstReleasedAt = "2026-12-02T00:00:00Z")

        val response = get("/products")

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(
            """{"items":[""" +
                """{"productCode":"game-new","title":"game-new 제목","shortDescription":"짧은 소개","thumbnailUrl":null,"price":12000,"currency":"KRW","genres":["ACTION","RPG"],"firstReleasedAt":"2026-12-03T00:00:00Z"},""" +
                """{"productCode":"game-mid","title":"game-mid 제목","shortDescription":"짧은 소개","thumbnailUrl":"https://cdn.example.com/t.png","price":12000,"currency":"KRW","genres":["ACTION","RPG"],"firstReleasedAt":"2026-12-02T00:00:00Z"},""" +
                """{"productCode":"game-old","title":"game-old 제목","shortDescription":"짧은 소개","thumbnailUrl":"https://cdn.example.com/t.png","price":12000,"currency":"KRW","genres":["ACTION","RPG"],"firstReleasedAt":"2026-12-01T00:00:00Z"}""" +
                """],"page":0,"size":20,"total":3}""",
            response.body(),
        )
    }

    @Test
    @DisplayName("page와 size로 나눠 읽고 total은 조건에 맞는 전체 수다. 최초 출시 시각이 같으면 상품 코드 순이다")
    fun pages() {
        listOf("game-c", "game-a", "game-e", "game-b", "game-d").forEach { put(it) }

        assertEquals(listOf("game-a", "game-b"), codes(get("/products?page=0&size=2")))
        assertEquals(listOf("game-c", "game-d"), codes(get("/products?page=1&size=2")))
        val last = get("/products?page=2&size=2")
        assertEquals(listOf("game-e"), codes(last))
        assertTrue(last.body().endsWith(""""page":2,"size":2,"total":5}"""), last.body())
        assertEquals(emptyList<String>(), codes(get("/products?page=3&size=2")))
    }

    @Test
    @DisplayName("q는 제목의 부분 일치이고 대소문자를 가리지 않는다. 앞뒤 공백은 지우고, 비어 있으면 전체다")
    fun searchesByTitle() {
        put("game-a", title = "Dragon Quest")
        put("game-b", title = "용의 전설")
        put("game-c", title = "Puzzle DRAGON")

        assertEquals(listOf("game-a", "game-c"), codes(get("/products?q=dragon")))
        assertEquals(listOf("game-a", "game-c"), codes(get("/products?q=" + encode("  DRAGON  "))))
        assertEquals(listOf("game-b"), codes(get("/products?q=" + encode("전설"))))
        assertEquals(emptyList<String>(), codes(get("/products?q=zelda")))
        assertEquals(3, codes(get("/products?q=")).size)
        assertEquals(3, codes(get("/products?q=" + encode("   "))).size)
        assertTrue(get("/products?q=dragon").body().contains(""""total":2"""))
    }

    @Test
    @DisplayName("q의 LIKE 특수 문자는 문자 그대로 찾는다")
    fun escapesLikeWildcards() {
        put("game-a", title = "100% Orange")
        put("game-b", title = "1000 Orange")
        put("game-c", title = "snake_case")
        put("game-d", title = "snakeXcase")
        put("game-e", title = "Wow! Game")

        assertEquals(listOf("game-a"), codes(get("/products?q=" + encode("100%"))))
        assertEquals(listOf("game-c"), codes(get("/products?q=" + encode("snake_"))))
        assertEquals(listOf("game-e"), codes(get("/products?q=" + encode("wow!"))))
        assertEquals(emptyList<String>(), codes(get("/products?q=" + encode("' or 1=1 --"))))
    }

    @Test
    @DisplayName("genres는 고른 장르를 모두 가진 상품만 답한다(AND). 쉼표로 잇거나 파라미터를 반복해도 같다")
    fun filtersByGenres() {
        put("game-a", genres = "ACTION,RPG")
        put("game-b", genres = "RPG")
        put("game-c", genres = "ACTION,PUZZLE,RPG")
        put("game-d", genres = "VISUAL_NOVEL")
        put("game-e", genres = "")

        assertEquals(listOf("game-a", "game-b", "game-c"), codes(get("/products?genres=RPG")))
        assertEquals(listOf("game-a", "game-c"), codes(get("/products?genres=RPG,ACTION")))
        assertEquals(listOf("game-a", "game-c"), codes(get("/products?genres=RPG&genres=ACTION")))
        assertEquals(listOf("game-c"), codes(get("/products?genres=ACTION,RPG,PUZZLE")))
        assertEquals(emptyList<String>(), codes(get("/products?genres=RACING")))
        assertEquals(listOf("game-d"), codes(get("/products?genres=VISUAL_NOVEL")))
        assertEquals(5, codes(get("/products")).size)
    }

    @Test
    @DisplayName("q, genres, sort를 함께 쓰면 모두 만족하는 상품을 그 순서로 답하고 total도 그 수다")
    fun combinesConditions() {
        put("game-a", title = "Dragon One", genres = "RPG", price = 3000)
        put("game-b", title = "Dragon Two", genres = "ACTION,RPG", price = 1000)
        put("game-c", title = "Dragon Three", genres = "ACTION", price = 500)
        put("game-d", title = "Knight", genres = "RPG", price = 100)

        val response = get("/products?q=dragon&genres=RPG&sort=PRICE_ASC")

        assertEquals(listOf("game-b", "game-a"), codes(response))
        assertTrue(response.body().contains(""""total":2"""), response.body())
    }

    @Test
    @DisplayName("sort는 NEWEST, PRICE_ASC, PRICE_DESC다. 가격이 같으면 상품 코드 순이다")
    fun sorts() {
        put("game-a", price = 2000, firstReleasedAt = "2026-12-01T00:00:00Z")
        put("game-b", price = 1000, firstReleasedAt = "2026-12-03T00:00:00Z")
        put("game-c", price = 2000, firstReleasedAt = "2026-12-02T00:00:00Z")
        put("game-d", price = 0, firstReleasedAt = "2026-12-04T00:00:00Z")

        assertEquals(listOf("game-d", "game-b", "game-c", "game-a"), codes(get("/products?sort=NEWEST")))
        assertEquals(listOf("game-d", "game-b", "game-a", "game-c"), codes(get("/products?sort=PRICE_ASC")))
        assertEquals(listOf("game-a", "game-c", "game-b", "game-d"), codes(get("/products?sort=PRICE_DESC")))
    }

    @Test
    @DisplayName("page, size가 범위 밖이면 400 STORE-002다")
    fun rejectsInvalidPage() {
        listOf("page=-1", "page=10001", "size=0", "size=101").forEach { query ->
            assertProblem(get("/products?$query"), 400, "STORE-002")
        }
    }

    @Test
    @DisplayName("q가 100자를 넘거나 genres, sort가 틀리면 400 STORE-003이다")
    fun rejectsInvalidSearch() {
        val queries = listOf(
            "q=" + "a".repeat(101),
            "genres=UNKNOWN",
            "genres=rpg",
            "genres=RPG,RPG",
            "genres=RPG&genres=RPG",
            "genres=RPG,",
            "sort=OLDEST",
            "sort=newest",
        )
        queries.forEach { query ->
            assertProblem(get("/products?$query"), 400, "STORE-003")
        }
        assertEquals(200, get("/products?q=" + "a".repeat(100)).statusCode())
        // 값이 빈 파라미터는 Spring이 없는 것으로 넘긴다. 조건이 없는 것과 같다.
        listOf("genres=", "sort=").forEach { query ->
            assertEquals(200, get("/products?$query").statusCode(), query)
        }
    }

    @Test
    @DisplayName("숫자가 아닌 page는 400 STORE-900이고 입력값을 응답에 싣지 않는다")
    fun rejectsMalformedParameter() {
        val response = get("/products?page=abc")

        assertProblem(response, 400, "STORE-900")
        assertFalse(response.body().contains("abc"), response.body())
    }

    @Test
    @DisplayName("상세는 상품 코드로 조회한다. 사본의 공개 값을 답한다")
    fun getsProduct() {
        put("game-a", title = "내 게임", genres = "ACTION,RPG", price = 15000, firstReleasedAt = "2026-12-01T01:02:03.123456Z")

        val response = get("/products/game-a")

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(
            """{"productCode":"game-a","title":"내 게임","shortDescription":"짧은 소개","thumbnailUrl":"https://cdn.example.com/t.png",""" +
                """"videoUrl":null,"content":"본문","price":15000,"currency":"KRW","genres":["ACTION","RPG"],"buildVersion":"1.0.0",""" +
                """"firstReleasedAt":"2026-12-01T01:02:03.123456Z","releasedAt":"2026-12-10T00:00:00Z"}""",
            response.body(),
        )
    }

    @Test
    @DisplayName("없는 상품 코드는 404 STORE-001이고 입력값을 응답에 싣지 않는다")
    fun unknownProductIsNotFound() {
        put("game-a")

        listOf("no-such-game", "GAME-A", "game-a%25").forEach { code ->
            val response = get("/products/$code")

            assertProblem(response, 404, "STORE-001")
            assertFalse(response.body().contains("no-such"), response.body())
        }
    }

    @Test
    @DisplayName("장르 목록은 인증 없이 조회되고 사본이 없어도 답한다")
    fun listsGenres() {
        val response = get("/genres")

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(
            """{"items":["ACTION","ADVENTURE","RPG","STRATEGY","SIMULATION","PUZZLE","SPORTS","RACING","RHYTHM","VISUAL_NOVEL"]}""",
            response.body(),
        )
    }

    @Test
    @DisplayName("조회 경로는 GET만 받는다. 없는 경로는 404다")
    fun rejectsOtherMethodsAndPaths() {
        assertProblem(send("POST", "/products"), 405, "STORE-900")
        assertProblem(send("DELETE", "/products/game-a"), 405, "STORE-900")
        assertProblem(get("/internal/products"), 404, "STORE-900")
        assertProblem(get("/no-such-path"), 404, "STORE-900")
    }

    private fun put(
        productCode: String,
        title: String = "$productCode 제목",
        genres: String = "ACTION,RPG",
        price: Long = 12000,
        thumbnailUrl: String? = "https://cdn.example.com/t.png",
        firstReleasedAt: String = "2026-12-01T00:00:00Z",
    ) {
        storeProductRepository.upsertIfNewer(
            productCode = productCode,
            contentVersion = 3,
            title = title,
            shortDescription = "짧은 소개",
            thumbnailUrl = thumbnailUrl,
            videoUrl = null,
            content = "본문",
            price = price,
            currency = "KRW",
            genres = genres,
            buildVersion = "1.0.0",
            firstReleasedAt = Instant.parse(firstReleasedAt),
            releasedAt = Instant.parse("2026-12-10T00:00:00Z"),
            syncedAt = Instant.parse("2026-12-10T00:00:01Z"),
        )
    }

    private fun get(path: String): HttpResponse<String> = send("GET", path)

    private fun send(method: String, path: String): HttpResponse<String> = client.send(
        HttpRequest.newBuilder(URI("http://localhost:$port$path")).method(method, HttpRequest.BodyPublishers.noBody()).build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    private fun codes(response: HttpResponse<String>): List<String> {
        assertEquals(200, response.statusCode(), response.body())
        return Regex(""""productCode":"([^"]*)"""").findAll(response.body()).map { it.groupValues[1] }.toList()
    }

    private fun assertProblem(response: HttpResponse<String>, status: Int, code: String) {
        assertEquals(status, response.statusCode(), response.body())
        assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""))
        assertTrue(response.body().contains("\"code\":\"$code\""), response.body())
    }
}
