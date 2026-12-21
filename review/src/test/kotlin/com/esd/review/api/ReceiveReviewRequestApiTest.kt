package com.esd.review.api

import com.esd.outbox.OutboxStore
import com.esd.review.PostgresTestConfiguration
import com.esd.review.TestKafka
import com.esd.review.application.ReceiveReviewRequest
import com.esd.review.storage.ReviewJpaRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import tools.jackson.databind.json.JsonMapper

// 실제 포트에 서버를 띄우고, studio 대신 테스트가 심사 요청을 Kafka topic studio.review-requested에 발행한다.
// 거절을 읽는 studio 자리에는 가짜 consumer(FakeStudio)를 세운다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReceiveReviewRequestApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val reviewJpaRepository: ReviewJpaRepository,
    @param:Autowired private val outboxStore: OutboxStore,
    @param:Autowired private val receiveReviewRequest: ReceiveReviewRequest,
    @param:Autowired private val jsonMapper: JsonMapper,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("studio가 발행한 심사 요청을 REQUESTED로 저장한다")
    fun storesReviewRequest() {
        val id = newId("rvw")

        ReviewRequests.publish(body(id, title = "첫 게임"))

        val stored = reviewJpaRepository.findById(id).orElseThrow()
        assertEquals("REQUESTED", stored.status)
        assertEquals("첫 게임", stored.title)
        assertEquals(3, stored.contentVersion)
        assertEquals(Instant.parse("2026-12-15T01:02:03.123456Z"), stored.requestedAt)
        // 스냅샷은 받은 내용 그대로 남는다.
        assertTrue(stored.snapshot.contains("\"buildChecksum\":\"${"a".repeat(64)}\""), stored.snapshot)
        assertTrue(stored.snapshot.contains("\"genres\":[\"ACTION\",\"PUZZLE\"]"), stored.snapshot)
        assertTrue(stored.snapshot.contains("\"videoUrl\":null"), stored.snapshot)
        assertTrue(outboxStore.findByKey(id).isEmpty())
    }

    @Test
    @DisplayName("같은 심사 요청을 다시 받으면 새로 만들지 않고 처음 것을 그대로 둔다. 거절도 발행하지 않는다")
    fun receivingAgainKeepsTheFirst() {
        val id = newId("rvw")
        ReviewRequests.publish(body(id, title = "처음 제목"))

        ReviewRequests.publish(body(id, title = "바뀐 제목"))
        repeat(6) { ReviewRequests.publish(body(id)) }
        // 이미 저장된 요청은 뒤에 틀린 값으로 다시 와도 거절하지 않는다.
        ReviewRequests.publish(body(id, title = ""))

        assertEquals("처음 제목", reviewJpaRepository.findById(id).orElseThrow().title)
        assertEquals(1, reviewJpaRepository.findAll().count { it.reviewId == id })
        assertTrue(outboxStore.findByKey(id).isEmpty())
    }

    @Test
    @DisplayName("값이 틀리거나 필드가 빠진 요청은 저장하지 않고 거절을 topic review.review-request-rejected에 발행한다. key는 심사 요청 id다")
    fun rejectsInvalidRequests() {
        val cases = listOf(
            "프로젝트 id" to { id: String -> body(id, projectId = "project-1") },
            "소유자 id" to { id: String -> body(id, ownerId = "someone") },
            "버전" to { id: String -> body(id, contentVersion = 0) },
            "빈 제목" to { id: String -> body(id, title = "") },
            "스냅샷 없음" to { id: String -> """{"reviewRequestId":"$id","requestedAt":"2026-12-15T01:02:03Z"}""" },
            "읽을 수 없는 요청 시각" to { id: String -> body(id).replace("2026-12-15T01:02:03.123456Z", "어제") },
            "빠진 필드" to { id: String -> body(id).replace("\"buildChecksum\": \"${"a".repeat(64)}\"", "\"buildChecksum\": null") },
            // snapshot 안의 type이 틀려도 심사 요청 id는 읽을 수 있어 거절한다(#466).
            "type이 틀린 필드" to { id: String -> body(id).replace("\"contentVersion\": 3", "\"contentVersion\": \"셋\"") },
            "객체가 온 필드" to { id: String -> body(id).replace("\"price\": 12000", "\"price\": {}") },
            "객체가 아닌 스냅샷" to { id: String -> """{"reviewRequestId":"$id","requestedAt":"2026-12-15T01:02:03Z","snapshot":[1]}""" },
            // 변환할 수 있는 값이어도 type이 다르면 거절한다. 숫자 자리의 숫자 문자열, 문자열 자리의 숫자다.
            "숫자 문자열" to { id: String -> body(id).replace("\"contentVersion\": 3", "\"contentVersion\": \"3\"") },
            "소수" to { id: String -> body(id).replace("\"price\": 12000", "\"price\": 12000.0") },
            "문자열 자리의 숫자" to { id: String -> body(id).replace("\"currency\": \"KRW\"", "\"currency\": 1") },
            "문자열이 아닌 장르" to { id: String -> body(id).replace("\"genres\": [", "\"genres\": [1, ") },
        )
        cases.forEach { (case, make) ->
            val id = newId("rvw")

            ReviewRequests.publish(make(id))

            assertFalse(reviewJpaRepository.existsById(id), case)
            val rejection = FakeStudio.awaitRejection(id) ?: fail("$case: 거절이 발행되지 않았다")
            assertEquals("REVIEW_REQUEST_REJECTED", rejection.headers["event-type"], case)
            assertTrue(rejection.body.startsWith("""{"reviewRequestId":"$id","rejectedAt":""""), rejection.body)
            val row = outboxStore.findByKey(id).single()
            assertEquals("REVIEW_REQUEST_REJECTED", row.type)
            assertEquals(row.payload, rejection.body)
        }
    }

    @Test
    @DisplayName("거절한 심사 요청 id로 고친 요청이 다시 와도 심사로 저장하지 않는다. 거절은 한 번만 발행한다")
    fun keepsRejectionOfTheId() {
        val id = newId("rvw")
        ReviewRequests.publish(body(id).replace("2026-12-15T01:02:03.123456Z", "어제"))
        FakeStudio.awaitRejection(id) ?: fail("거절이 발행되지 않았다")

        // studio는 이 요청을 이미 FAILED로 끝냈다. 같은 id의 올바른 요청을 받아 주면 끝난 요청이 심사 대기열에 남는다(#474).
        ReviewRequests.publish(body(id))
        ReviewRequests.publish(body(id, title = ""))

        assertFalse(reviewJpaRepository.existsById(id))
        assertEquals(listOf("REVIEW_REQUEST_REJECTED"), outboxStore.findByKey(id).map { it.type })
    }

    @Test
    @DisplayName("같은 id의 올바른 요청과 틀린 요청을 동시에 처리해도 심사와 거절 가운데 하나만 남는다")
    fun acceptsOrRejectsButNotBoth() {
        repeat(30) { round ->
            val id = newId("rvw")
            val message = jsonMapper.readValue(body(id), ReviewRequestMessage::class.java)
            val snapshot = message.snapshot!!.toSnapshot()
            val start = CountDownLatch(1)
            val tasks = listOf(message.requestedAt, "어제").map { requestedAt ->
                CompletableFuture.runAsync {
                    start.await()
                    receiveReviewRequest.execute(id, requestedAt, snapshot)
                }
            }
            start.countDown()
            tasks.forEach { it.get(10, TimeUnit.SECONDS) }

            val accepted = reviewJpaRepository.existsById(id)
            val rejected = outboxStore.findByKey(id).isNotEmpty()
            assertTrue(accepted != rejected, "round $round: accepted=$accepted rejected=$rejected")
        }
    }

    @Test
    @DisplayName("알릴 대상을 알 수 없는 요청(깨진 본문, 심사 요청 id가 아닌 값)은 거절도 발행하지 않고 넘긴다. 뒤에 온 요청을 계속 읽는다")
    fun skipsUnreadableRequests() {
        val before = FakeStudio.received.size
        listOf("{", "\"text\"", body("rvw_1"), body(newId("prj")), """{"requestedAt":"2026-12-15T01:02:03Z"}""").forEach {
            ReviewRequests.publish(it)
        }

        val id = newId("rvw")
        ReviewRequests.publish(body(id))

        assertTrue(reviewJpaRepository.existsById(id))
        assertEquals(before, FakeStudio.received.size)
        // 변환하지 못해 넘긴 메시지는 dead letter topic에 본문 그대로 남는다.
        val dead = TestKafka.read("studio.review-requested.dlt")
        assertTrue(dead.any { it.value() == "{" }, dead.map { it.value() }.toString())
        assertTrue(dead.all { String(it.headers().lastHeader("kafka_dlt-original-topic").value()) == "studio.review-requested" })
    }

    @Test
    @DisplayName("HTTP로 심사 요청을 받던 경로는 없다. studio의 서비스 토큰으로 호출해도 403이고 저장하지 않는다")
    fun httpPathIsGone() {
        val id = newId("rvw")

        val response = post(body(id))

        assertEquals(403, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"code\":\"REVIEW-002\""), response.body())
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

    // studio가 발행하는 본문과 같은 모양.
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
