package com.esd.review.api

import com.esd.review.PostgresTestConfiguration
import com.esd.review.storage.ReviewJpaRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 실제 포트에 서버를 띄우고, studio 대신 테스트가 서명한 내부 토큰으로 심사 요청을 넘긴다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReceiveReviewRequestApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val reviewJpaRepository: ReviewJpaRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("studio가 넘긴 심사 요청을 REQUESTED로 저장하고 201로 답한다")
    fun storesReviewRequest() {
        val id = newId("rvw")

        val response = post(body(id, title = "첫 게임"))

        assertEquals(201, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"id\":\"$id\""), response.body())
        assertTrue(response.body().contains("\"status\":\"REQUESTED\""), response.body())
        assertTrue(response.body().contains("\"requestedAt\":\"2026-12-15T01:02:03.123456Z\""), response.body())
        val stored = reviewJpaRepository.findById(id).orElseThrow()
        assertEquals("REQUESTED", stored.status)
        assertEquals("첫 게임", stored.title)
        assertEquals(3, stored.contentVersion)
        // 스냅샷은 받은 내용 그대로 남는다.
        assertTrue(stored.snapshot.contains("\"buildChecksum\":\"${"a".repeat(64)}\""), stored.snapshot)
        assertTrue(stored.snapshot.contains("\"genres\":[\"ACTION\",\"PUZZLE\"]"), stored.snapshot)
        assertTrue(stored.snapshot.contains("\"videoUrl\":null"), stored.snapshot)
    }

    @Test
    @DisplayName("같은 심사 요청을 다시 받으면 새로 만들지 않고 200으로 처음 것을 답한다")
    fun receivingAgainKeepsTheFirst() {
        val id = newId("rvw")
        val first = post(body(id, title = "처음 제목"))

        val second = post(body(id, title = "바뀐 제목"))

        assertEquals(201, first.statusCode(), first.body())
        assertEquals(200, second.statusCode(), second.body())
        assertEquals(first.body(), second.body())
        assertEquals("처음 제목", reviewJpaRepository.findById(id).orElseThrow().title)
        assertEquals(1, reviewJpaRepository.findAll().count { it.reviewId == id })
    }

    @Test
    @DisplayName("같은 요청이 동시에 와도 심사는 하나다")
    fun concurrentDuplicatesCreateOne() {
        val id = newId("rvw")

        val statuses = ConcurrentLinkedQueue<Int>()
        val threads = (1..8).map { Thread.ofVirtual().start { statuses.add(post(body(id)).statusCode()) } }
        threads.forEach { it.join() }

        assertEquals(1, statuses.count { it == 201 }, statuses.toString())
        assertEquals(7, statuses.count { it == 200 }, statuses.toString())
        assertEquals(1, reviewJpaRepository.findAll().count { it.reviewId == id })
    }

    @Test
    @DisplayName("내부 토큰이 없거나 확인에 실패하면 401 REVIEW-001이고 저장하지 않는다")
    fun rejectsUnauthenticated() {
        val tokens = mapOf(
            "토큰 없음" to null,
            "gateway의 키로 studio라고 적음" to
                InternalTokens.sign(issuer = "studio", kid = InternalTokens.GATEWAY_KID, key = InternalTokens.GATEWAY_KEY),
            "계정 타입이 없는 게이트웨이의 토큰" to InternalTokens.signAccount(accountType = null),
            "다른 서비스에게 간 토큰" to InternalTokens.sign(audience = listOf("studio")),
        )
        tokens.forEach { (case, token) ->
            val id = newId("rvw")

            val response = post(body(id), token)

            assertEquals(401, response.statusCode(), case)
            assertTrue(response.body().contains("\"code\":\"REVIEW-001\""), response.body())
            assertFalse(reviewJpaRepository.existsById(id), case)
        }
    }

    @Test
    @DisplayName("studio가 아닌 서비스나 사용자가 부르면 403 REVIEW-002다")
    fun rejectsOtherCallers() {
        val tokens = mapOf(
            "다른 서비스" to InternalTokens.sign(issuer = "catalog", kid = InternalTokens.CATALOG_KID, key = InternalTokens.CATALOG_KEY),
            "게이트웨이가 넘긴 심사자" to InternalTokens.signAccount(accountType = "REVIEWER"),
            "게이트웨이가 넘긴 창작자" to InternalTokens.signAccount(accountType = "CREATOR"),
        )
        tokens.forEach { (case, token) ->
            val id = newId("rvw")

            val response = post(body(id), token)

            assertEquals(403, response.statusCode(), case)
            assertTrue(response.body().contains("\"code\":\"REVIEW-002\""), response.body())
            assertFalse(reviewJpaRepository.existsById(id), case)
        }
    }

    @Test
    @DisplayName("id의 모양이나 값이 틀리면 400 REVIEW-003이다")
    fun rejectsInvalidValues() {
        val bodies = mapOf(
            "심사 요청 id" to body("rvw_1"),
            "다른 접두어의 id" to body(newId("prj")),
            "프로젝트 id" to body(newId("rvw"), projectId = "project-1"),
            "소유자 id" to body(newId("rvw"), ownerId = "someone"),
            "버전" to body(newId("rvw"), contentVersion = 0),
            "빈 제목" to body(newId("rvw"), title = ""),
        )
        bodies.forEach { (case, body) ->
            val response = post(body)

            assertEquals(400, response.statusCode(), case)
            assertTrue(response.body().contains("\"code\":\"REVIEW-003\""), "$case: ${response.body()}")
        }
    }

    @Test
    @DisplayName("본문이 깨졌거나 필드가 빠지면 400 REVIEW-900이고, 응답에 입력값을 싣지 않는다")
    fun rejectsBrokenBody() {
        val id = newId("rvw")
        val bodies = listOf(
            "{",
            """{"reviewRequestId":"$id"}""",
            """{"reviewRequestId":"$id","requestedAt":"어제","snapshot":{}}""",
            body(id).replace("\"buildChecksum\": \"${"a".repeat(64)}\"", "\"buildChecksum\": null"),
        )
        bodies.forEach { body ->
            val response = post(body)

            assertEquals(400, response.statusCode(), body)
            assertTrue(response.body().contains("\"code\":\"REVIEW-900\""), response.body())
            assertFalse(response.body().contains(id), response.body())
        }
        assertFalse(reviewJpaRepository.existsById(id))
    }

    @Test
    @DisplayName("규칙에 적지 않은 경로는 아무도 쓰지 못한다. 토큰이 없으면 401, studio라도 403이다")
    fun deniesPathsWithoutRule() {
        val anonymous = get("/internal/nope", token = null)
        val studio = get("/internal/nope", token = InternalTokens.sign())

        assertEquals(401, anonymous.statusCode())
        assertTrue(anonymous.body().contains("\"code\":\"REVIEW-001\""), anonymous.body())
        assertEquals(403, studio.statusCode())
        assertTrue(studio.body().contains("\"code\":\"REVIEW-002\""), studio.body())
    }

    @Test
    @DisplayName("Security가 거절한 응답도 다른 오류와 같은 모양이고, 세션 쿠키나 로그인 안내를 싣지 않는다")
    fun answersProblemWhenSecurityRejects() {
        val response = post(body(newId("rvw")), token = null)

        assertEquals(401, response.statusCode())
        assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""))
        assertTrue(response.body().contains("\"type\":\"about:blank\""), response.body())
        assertTrue(response.body().contains("\"traceId\":\""), response.body())
        assertFalse(response.headers().firstValue("Set-Cookie").isPresent)
        assertFalse(response.headers().firstValue("WWW-Authenticate").isPresent)
    }

    @Test
    @DisplayName("health는 토큰 없이 답하지만, 틀린 토큰을 들고 오면 401이다")
    fun healthIsOpenButRejectsBadToken() {
        assertEquals(200, get("/actuator/health", token = null).statusCode())
        assertEquals(401, get("/actuator/health", token = "not-a-jwt").statusCode())
    }

    private fun get(path: String, token: String?): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path")).GET()
        if (token != null) {
            builder.header("X-Internal-Token", token)
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun post(body: String, token: String? = InternalTokens.sign()): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/internal/review-requests"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
        if (token != null) {
            builder.header("X-Internal-Token", token)
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun newId(prefix: String): String = prefix + "_" + UUID.randomUUID().toString().replace("-", "")

    // studio가 보내는 본문과 같은 모양.
    private fun body(
        reviewRequestId: String,
        projectId: String = newId("prj"),
        ownerId: String = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        contentVersion: Long = 3,
        title: String = "게임 제목",
    ): String = """
        {
          "reviewRequestId": "$reviewRequestId",
          "requestedAt": "2026-12-15T01:02:03.123456Z",
          "snapshot": {
            "projectId": "$projectId",
            "productCode": "game.one",
            "ownerId": "$ownerId",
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
}
