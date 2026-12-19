package com.esd.review.api

import com.esd.review.PostgresTestConfiguration
import com.esd.review.storage.ReviewJpaRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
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
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

// 실제 포트에 서버를 띄우고, 게이트웨이 대신 테스트가 서명한 내부 토큰으로 심사자의 요청을 보낸다.
// 심사는 studio가 넘기는 경로로 넣는다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReviewApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val reviewJpaRepository: ReviewJpaRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()
    private val jsonMapper = JsonMapper.builder().build()

    @BeforeEach
    fun clear() {
        // 목록의 순서와 전체 수를 보려면 다른 테스트가 넣은 심사가 없어야 한다.
        reviewJpaRepository.deleteAll()
    }

    @Test
    @DisplayName("심사자는 대기 중인 심사를 먼저 요청한 것부터 본다. 목록에는 스냅샷을 싣지 않는다")
    fun listsPendingOldestFirst() {
        val later = receive(requestedAt = "2026-12-15T03:00:00Z", title = "나중 게임")
        val earlier = receive(requestedAt = "2026-12-15T01:00:00Z", title = "먼저 게임")

        val response = get("/reviews")

        assertEquals(200, response.statusCode(), response.body())
        val body = jsonMapper.readTree(response.body())
        assertEquals(listOf(earlier, later), body["items"].toList().map { it["id"].asString() })
        assertEquals(2, body["total"].asLong())
        assertEquals(0, body["page"].asInt())
        assertEquals(20, body["size"].asInt())
        val first = body["items"][0]
        assertEquals("먼저 게임", first["title"].asString())
        assertEquals("game.one", first["productCode"].asString())
        assertEquals("REQUESTED", first["status"].asString())
        assertEquals(3, first["contentVersion"].asLong())
        assertEquals(Instant.parse("2026-12-15T01:00:00Z"), Instant.parse(first["requestedAt"].asString()))
        assertFalse(first.has("snapshot"), response.body())
    }

    @Test
    @DisplayName("목록은 페이지로 나뉘고, 요청 시각이 같아도 쪽 사이에 겹치거나 빠지지 않는다")
    fun pagesWithoutOverlap() {
        val ids = (1..5).map { receive(requestedAt = "2026-12-15T01:00:00Z") }

        val pages = (0..2).map { jsonMapper.readTree(get("/reviews?page=$it&size=2").body()) }

        assertEquals(listOf(2, 2, 1), pages.map { it["items"].size() })
        assertEquals(ids.sorted(), pages.flatMap { page -> page["items"].toList().map { it["id"].asString() } })
        pages.forEach { assertEquals(5, it["total"].asLong()) }
        assertEquals(0, jsonMapper.readTree(get("/reviews?page=3&size=2").body())["items"].size())
    }

    @Test
    @DisplayName("대기 중인 심사가 없으면 빈 목록이다")
    fun emptyList() {
        val body = jsonMapper.readTree(get("/reviews").body())

        assertEquals(0, body["items"].size())
        assertEquals(0, body["total"].asLong())
    }

    @Test
    @DisplayName("상세는 요청 시점의 스냅샷을 그대로 싣는다")
    fun detailCarriesSnapshot() {
        val id = receive(requestedAt = "2026-12-15T01:02:03.123456Z", title = "첫 게임")

        val response = get("/reviews/$id")

        assertEquals(200, response.statusCode(), response.body())
        val body = jsonMapper.readTree(response.body())
        assertEquals(id, body["id"].asString())
        assertEquals("REQUESTED", body["status"].asString())
        assertEquals("첫 게임", body["title"].asString())
        assertEquals("2026-12-15T01:02:03.123456Z", body["requestedAt"].asString())
        assertTrue(body.has("receivedAt"), response.body())
        val snapshot: JsonNode = body["snapshot"]
        assertEquals("첫 게임", snapshot["title"].asString())
        assertEquals("짧은 소개", snapshot["shortDescription"].asString())
        assertEquals("본문", snapshot["content"].asString())
        assertEquals(12000, snapshot["price"].asLong())
        assertEquals("KRW", snapshot["currency"].asString())
        assertEquals(listOf("ACTION", "PUZZLE"), snapshot["genres"].toList().map { it.asString() })
        assertTrue(snapshot["videoUrl"].isNull, response.body())
        assertEquals("1.0.0", snapshot["buildVersion"].asString())
        assertEquals("a".repeat(64), snapshot["buildChecksum"].asString())
        assertEquals(body["projectId"].asString(), snapshot["projectId"].asString())
    }

    @Test
    @DisplayName("없는 심사나 id의 모양이 틀린 심사는 404 REVIEW-004이고, 응답에 입력값을 싣지 않는다")
    fun unknownReviewIsNotFound() {
        listOf(newId("rvw"), "rvw_1", newId("prj"), "nope").forEach { id ->
            val response = get("/reviews/$id")

            assertEquals(404, response.statusCode(), id)
            assertTrue(response.body().contains("\"code\":\"REVIEW-004\""), response.body())
            assertFalse(response.body().contains(id), response.body())
        }
    }

    @Test
    @DisplayName("심사자가 아닌 계정이나 서비스는 목록도 상세도 403 REVIEW-002다")
    fun onlyReviewerCanRead() {
        val id = receive()
        val tokens = mapOf(
            "창작자" to InternalTokens.signAccount(accountType = "CREATOR"),
            "일반 회원" to InternalTokens.signAccount(accountType = "MEMBER"),
            "소문자로 적은 타입" to InternalTokens.signAccount(accountType = "reviewer"),
            "studio" to InternalTokens.sign(),
        )
        tokens.forEach { (case, token) ->
            listOf("/reviews", "/reviews/$id").forEach { path ->
                val response = get(path, token)

                assertEquals(403, response.statusCode(), "$case $path")
                assertTrue(response.body().contains("\"code\":\"REVIEW-002\""), response.body())
                assertFalse(response.body().contains(id), response.body())
            }
        }
    }

    @Test
    @DisplayName("토큰이 없거나 확인에 실패하면 401 REVIEW-001이다")
    fun rejectsUnauthenticated() {
        val id = receive()
        val tokens = mapOf(
            "토큰 없음" to null,
            "studio의 키로 gateway라고 적음" to InternalTokens.sign(issuer = "gateway", subject = REVIEWER_ID, accountType = "REVIEWER"),
            "다른 서비스에게 간 토큰" to InternalTokens.sign(
                issuer = "gateway",
                audience = listOf("studio"),
                kid = InternalTokens.GATEWAY_KID,
                key = InternalTokens.GATEWAY_KEY,
                subject = REVIEWER_ID,
                accountType = "REVIEWER",
            ),
            "계정 id 없음" to InternalTokens.signAccount(subject = null),
        )
        tokens.forEach { (case, token) ->
            listOf("/reviews", "/reviews/$id").forEach { path ->
                val response = get(path, token)

                assertEquals(401, response.statusCode(), "$case $path")
                assertTrue(response.body().contains("\"code\":\"REVIEW-001\""), response.body())
            }
        }
    }

    @Test
    @DisplayName("page나 size가 범위를 벗어나면 400 REVIEW-005, 숫자가 아니면 400 REVIEW-900이다")
    fun rejectsInvalidPage() {
        listOf("page=-1", "page=10001", "size=0", "size=101").forEach { query ->
            val response = get("/reviews?$query")

            assertEquals(400, response.statusCode(), query)
            assertTrue(response.body().contains("\"code\":\"REVIEW-005\""), response.body())
        }
        val notNumber = get("/reviews?page=abc")
        assertEquals(400, notNumber.statusCode())
        assertTrue(notNumber.body().contains("\"code\":\"REVIEW-900\""), notNumber.body())
    }

    @Test
    @DisplayName("심사자라도 규칙에 적지 않은 경로와 메서드는 쓰지 못한다")
    fun reviewerCannotUseOtherPaths() {
        val id = receive()

        assertEquals(403, get("/reviews/$id/anything").statusCode())
        assertEquals(403, send("DELETE", "/reviews/$id", InternalTokens.signAccount()).statusCode())
        assertEquals(403, send("POST", "/reviews", InternalTokens.signAccount()).statusCode())
        assertTrue(reviewJpaRepository.existsById(id))
    }

    private fun get(path: String, token: String? = InternalTokens.signAccount()): HttpResponse<String> = send("GET", path, token)

    private fun send(method: String, path: String, token: String?, body: String? = null): HttpResponse<String> {
        val publisher = body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .method(method, publisher)
            .header("Content-Type", "application/json")
        if (token != null) {
            builder.header("X-Internal-Token", token)
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    // studio가 넘기는 경로로 심사를 하나 넣고 그 id를 돌려준다.
    private fun receive(requestedAt: String = "2026-12-15T01:02:03Z", title: String = "게임 제목"): String {
        val id = newId("rvw")
        val body = """
            {
              "reviewRequestId": "$id",
              "requestedAt": "$requestedAt",
              "snapshot": {
                "projectId": "${newId("prj")}",
                "productCode": "game.one",
                "ownerId": "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "contentVersion": 3,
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
        val response = send("POST", "/internal/review-requests", InternalTokens.sign(), body)
        assertEquals(201, response.statusCode(), response.body())
        return id
    }

    private fun newId(prefix: String): String = prefix + "_" + UUID.randomUUID().toString().replace("-", "")

    companion object {
        private const val REVIEWER_ID = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
    }
}
