package com.esd.review.api

import com.esd.review.PostgresTestConfiguration
import com.esd.review.application.RelayOutbox
import com.esd.review.storage.OutboxRepository
import com.esd.review.storage.ReviewRepository
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import tools.jackson.databind.json.JsonMapper

// 실제 포트에 서버를 띄우고, 게이트웨이 대신 테스트가 서명한 내부 토큰으로 심사자의 판정을 보낸다.
// 판정을 알릴 studio 자리에는 가짜 서버(FakeStudio)를 세운다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeStudioConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReviewDecisionApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val reviewRepository: ReviewRepository,
    @param:Autowired private val outboxRepository: OutboxRepository,
    @param:Autowired private val relayOutbox: RelayOutbox,
    @param:Autowired private val jdbcClient: JdbcClient,
) {
    private val client: HttpClient = HttpClient.newHttpClient()
    private val jsonMapper = JsonMapper.builder().build()

    @BeforeEach
    fun resetFakeStudio() {
        FakeStudio.reset()
    }

    @Test
    @DisplayName("승인하면 studio에 결과를 한 번 알린다. 본문은 심사 id, 상태, 판정 시각이고 사유는 null이다")
    fun sendsApprovalToStudio() {
        val id = receive()

        val response = approve(id)

        assertEquals(200, response.statusCode(), response.body())
        val sent = FakeStudio.receivedFor(id).single()
        assertEquals("POST", sent.method)
        assertEquals("/internal/review-results", sent.path)
        assertTrue(sent.contentType.orEmpty().startsWith("application/json"), sent.contentType)
        val body = jsonMapper.readTree(sent.body)
        assertEquals(id, body["reviewRequestId"].asString())
        assertEquals("APPROVED", body["status"].asString())
        assertTrue(body["rejectionReason"].isNull, sent.body)
        // 저장한 판정 시각과 같은 값을 보낸다.
        assertEquals(reviewRepository.findById(id).orElseThrow().decidedAt, Instant.parse(body["decidedAt"].asString()))
    }

    @Test
    @DisplayName("반려하면 사유와 함께 알린다")
    fun sendsRejectionToStudio() {
        val id = receive()

        reject(id, "썸네일이 본문과 맞지 않습니다.")

        val body = jsonMapper.readTree(FakeStudio.receivedFor(id).single().body)
        assertEquals("REJECTED", body["status"].asString())
        assertEquals("썸네일이 본문과 맞지 않습니다.", body["rejectionReason"].asString())
    }

    @Test
    @DisplayName("studio를 부를 때 iss=review, aud=studio이고 sub가 없는 60초짜리 서비스 토큰을 싣는다")
    fun signsServiceToken() {
        val id = receive()

        approve(id)

        val jwt = SignedJWT.parse(FakeStudio.receivedFor(id).single().token)
        assertEquals(JWSAlgorithm.HS256, jwt.header.algorithm)
        assertEquals("review-test-key", jwt.header.keyID)
        assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode("cmV2aWV3LXRvLXN0dWRpby10ZXN0LWtleS0zMmJ5dGU="))))
        val claims = jwt.jwtClaimsSet
        assertEquals("review", claims.issuer)
        assertEquals(listOf("studio"), claims.audience)
        assertNull(claims.subject)
        assertNull(claims.getClaim("account_type"))
        assertEquals(Duration.ofSeconds(60), Duration.between(claims.issueTime.toInstant(), claims.expirationTime.toInstant()))
    }

    @Test
    @DisplayName("판정하면 outbox에 한 행이 남고, 바로 전달돼 발행된 것으로 적힌다. key는 심사 id다")
    fun publishesThroughOutbox() {
        val id = receive()

        approve(id)

        val row = outbox(id).single()
        assertEquals("REVIEW_RESULT", row.type)
        assertEquals(1, row.attempts)
        assertNotNull(row.publishedAt)
        assertNull(row.failedAt)
        // 보낸 본문은 outbox에 저장한 payload 그대로다.
        assertEquals(row.payload, FakeStudio.receivedFor(id).single().body)
    }

    @Test
    @DisplayName("studio가 5xx로 답해도 판정은 저장되고 200이다. relay가 다시 전달한다")
    fun relayDeliversAfterFailure() {
        val id = receive()
        FakeStudio.status = 503

        val response = reject(id, "사유")

        assertEquals(200, response.statusCode(), response.body())
        assertEquals("REJECTED", reviewRepository.findById(id).orElseThrow().status)
        val pending = outbox(id).single()
        assertEquals(1, pending.attempts)
        assertNull(pending.publishedAt)
        assertNull(pending.failedAt)
        assertTrue(pending.nextAttemptAt.isAfter(pending.createdAt))

        // 다음 시도 시각 전에는 relay가 집지 않는다.
        FakeStudio.status = 200
        relayOutbox.execute()
        assertEquals(1, FakeStudio.receivedFor(id).size)

        awaitDue(id)
        relayOutbox.execute()

        val published = outbox(id).single()
        assertEquals(2, published.attempts)
        assertNotNull(published.publishedAt)
        val sent = FakeStudio.receivedFor(id)
        assertEquals(2, sent.size)
        assertEquals(sent[0].body, sent[1].body)

        // 발행된 것은 다시 보내지 않는다.
        relayOutbox.execute()
        assertEquals(2, FakeStudio.receivedFor(id).size)
    }

    @Test
    @DisplayName("studio가 4xx로 거절하면 판정은 그대로고 outbox에 실패로 남는다. 다시 보내지 않는다")
    fun rejectedResultIsNotRetried() {
        listOf(400, 401, 403, 404, 409).forEach { status ->
            val id = receive()
            FakeStudio.status = status

            val response = approve(id)

            assertEquals(200, response.statusCode(), "studio $status: ${response.body()}")
            assertEquals("APPROVED", reviewRepository.findById(id).orElseThrow().status)
            val failed = outbox(id).single()
            assertNotNull(failed.failedAt)
            assertEquals(status, failed.failedStatus)
            assertNull(failed.publishedAt)

            FakeStudio.status = 200
            relayOutbox.execute()
            assertEquals(1, FakeStudio.receivedFor(id).size)
        }
    }

    @Test
    @DisplayName("같은 판정을 다시 보내거나 다른 판정이 거절될 때는 outbox에 더 넣지 않고 studio에 다시 알리지 않는다")
    fun doesNotSendAgain() {
        val id = receive()
        approve(id)

        assertEquals(200, approve(id, REVIEWER_B).statusCode())
        assertEquals(409, reject(id, "뒤늦은 반려").statusCode())

        assertEquals(1, outbox(id).size)
        assertEquals(1, FakeStudio.receivedFor(id).size)
    }

    @Test
    @DisplayName("사유가 틀렸거나 없는 심사면 studio를 부르지 않는다")
    fun doesNotSendWhenRejectedEarly() {
        val id = receive()

        post("/reviews/$id/rejection", """{"reason":""}""")
        approve(newId("rvw"))

        assertTrue(FakeStudio.received.isEmpty(), FakeStudio.received.map { it.body }.toString())
    }

    @Test
    @DisplayName("심사자가 승인하면 APPROVED가 되고, 누가 언제 했는지 남는다. 사유는 없다")
    fun approves() {
        val id = receive()

        val response = approve(id)

        assertEquals(200, response.statusCode(), response.body())
        val body = jsonMapper.readTree(response.body())
        assertEquals(id, body["id"].asString())
        assertEquals("APPROVED", body["status"].asString())
        assertEquals(REVIEWER_A, body["decidedBy"].asString())
        assertFalse(body["decidedAt"].isNull, response.body())
        assertTrue(body["rejectionReason"].isNull, response.body())
        assertEquals("게임 제목", body["snapshot"]["title"].asString())
        val stored = reviewRepository.findById(id).orElseThrow()
        assertEquals("APPROVED", stored.status)
        assertEquals(REVIEWER_A, stored.decidedBy)
        assertNull(stored.rejectionReason)
    }

    @Test
    @DisplayName("승인은 본문을 보지 않는다. 사유를 적어 보내도 남지 않는다")
    fun approvalIgnoresBody() {
        val id = receive()

        val response = post("/reviews/$id/approval", """{"reason":"좋아요"}""")

        assertEquals(200, response.statusCode(), response.body())
        assertNull(reviewRepository.findById(id).orElseThrow().rejectionReason)
    }

    @Test
    @DisplayName("사유를 적어 반려하면 REJECTED가 되고, 앞뒤 공백을 뗀 사유가 남는다")
    fun rejects() {
        val id = receive()

        val response = reject(id, "  썸네일이 본문과 맞지 않습니다.  ")

        assertEquals(200, response.statusCode(), response.body())
        val body = jsonMapper.readTree(response.body())
        assertEquals("REJECTED", body["status"].asString())
        assertEquals("썸네일이 본문과 맞지 않습니다.", body["rejectionReason"].asString())
        assertEquals(REVIEWER_A, body["decidedBy"].asString())
        assertEquals("REJECTED", reviewRepository.findById(id).orElseThrow().status)
    }

    @Test
    @DisplayName("반려 사유가 없거나 비었거나 2000자를 넘으면 400 REVIEW-007이고 판정하지 않는다")
    fun rejectionNeedsReason() {
        val id = receive()
        val bodies = mapOf(
            "사유 없음" to "{}",
            "null" to """{"reason":null}""",
            "빈 문자열" to """{"reason":""}""",
            "공백뿐" to """{"reason":"   "}""",
            "2001자" to """{"reason":"${"가".repeat(2001)}"}""",
        )
        bodies.forEach { (case, body) ->
            val response = post("/reviews/$id/rejection", body)

            assertEquals(400, response.statusCode(), case)
            assertTrue(response.body().contains("\"code\":\"REVIEW-007\""), "$case: ${response.body()}")
        }
        assertEquals("REQUESTED", reviewRepository.findById(id).orElseThrow().status)

        // 2000자는 받는다.
        assertEquals(200, reject(id, "가".repeat(2000)).statusCode())
    }

    @Test
    @DisplayName("반려에 본문이 없거나 깨졌으면 400 REVIEW-900이다")
    fun rejectionNeedsBody() {
        val id = receive()

        listOf(null, "{").forEach { body ->
            val response = post("/reviews/$id/rejection", body)

            assertEquals(400, response.statusCode(), response.body())
            assertTrue(response.body().contains("\"code\":\"REVIEW-900\""), response.body())
        }
        assertEquals("REQUESTED", reviewRepository.findById(id).orElseThrow().status)
    }

    @Test
    @DisplayName("같은 판정을 다시 보내면 200이고 처음 판정한 사람, 시각, 사유가 그대로다")
    fun sameDecisionAgainKeepsTheFirst() {
        val approved = receive()
        val firstApproval = approve(approved, REVIEWER_A)
        val secondApproval = approve(approved, REVIEWER_B)

        assertEquals(200, secondApproval.statusCode(), secondApproval.body())
        assertEquals(firstApproval.body(), secondApproval.body())

        val rejected = receive()
        val firstRejection = reject(rejected, "처음 사유", REVIEWER_A)
        val secondRejection = reject(rejected, "바뀐 사유", REVIEWER_B)

        assertEquals(200, secondRejection.statusCode(), secondRejection.body())
        assertEquals(firstRejection.body(), secondRejection.body())
        val stored = reviewRepository.findById(rejected).orElseThrow()
        assertEquals("처음 사유", stored.rejectionReason)
        assertEquals(REVIEWER_A, stored.decidedBy)
    }

    @Test
    @DisplayName("확정된 판정은 바꿀 수 없다. 다른 판정을 보내면 409 REVIEW-006이다")
    fun decidedReviewCannotChange() {
        val approved = receive()
        approve(approved)
        val rejected = receive()
        reject(rejected, "사유")

        val rejectApproved = reject(approved, "뒤늦은 반려")
        val approveRejected = approve(rejected)

        listOf(rejectApproved, approveRejected).forEach { response ->
            assertEquals(409, response.statusCode(), response.body())
            assertTrue(response.body().contains("\"code\":\"REVIEW-006\""), response.body())
        }
        assertEquals("APPROVED", reviewRepository.findById(approved).orElseThrow().status)
        assertNull(reviewRepository.findById(approved).orElseThrow().rejectionReason)
        assertEquals("REJECTED", reviewRepository.findById(rejected).orElseThrow().status)
    }

    @Test
    @DisplayName("두 심사자가 동시에 승인과 반려를 보내도 판정은 하나만 남는다")
    fun concurrentDecisionsKeepOne() {
        repeat(5) {
            val id = receive()

            val statuses = ConcurrentLinkedQueue<Pair<String, Int>>()
            val threads = (1..8).map { n ->
                Thread.ofVirtual().start {
                    val reviewer = if (n % 2 == 0) REVIEWER_A else REVIEWER_B
                    val result = if (n % 2 == 0) {
                        "APPROVED" to approve(id, reviewer).statusCode()
                    } else {
                        "REJECTED" to reject(id, "사유 $n", reviewer).statusCode()
                    }
                    statuses.add(result)
                }
            }
            threads.forEach { it.join() }

            // 남은 판정과 같은 쪽은 모두 200, 다른 쪽은 모두 409다.
            val stored = reviewRepository.findById(id).orElseThrow()
            assertTrue(stored.status in listOf("APPROVED", "REJECTED"), stored.status)
            statuses.forEach { (decision, status) ->
                assertEquals(if (decision == stored.status) 200 else 409, status, "$decision ${stored.status} $statuses")
            }
            assertEquals(stored.status == "REJECTED", stored.rejectionReason != null)
            // studio에는 남은 판정 하나만 간다.
            val sent = FakeStudio.receivedFor(id).single()
            assertEquals(stored.status, jsonMapper.readTree(sent.body)["status"].asString())
        }
    }

    @Test
    @DisplayName("판정한 심사는 대기 목록에서 빠지고, 상세에는 판정이 보인다")
    fun decidedReviewLeavesPendingList() {
        val id = receive()
        assertTrue(get("/reviews?size=100").body().contains(id))

        reject(id, "사유")

        assertFalse(get("/reviews?size=100").body().contains(id))
        val detail = jsonMapper.readTree(get("/reviews/$id").body())
        assertEquals("REJECTED", detail["status"].asString())
        assertEquals("사유", detail["rejectionReason"].asString())
    }

    @Test
    @DisplayName("판정 전의 상세에는 판정 값이 null이다")
    fun pendingDetailHasNoDecision() {
        val detail = jsonMapper.readTree(get("/reviews/${receive()}").body())

        assertTrue(detail["decidedBy"].isNull)
        assertTrue(detail["decidedAt"].isNull)
        assertTrue(detail["rejectionReason"].isNull)
    }

    @Test
    @DisplayName("없는 심사나 id의 모양이 틀린 심사를 판정하면 404 REVIEW-004다")
    fun unknownReviewIsNotFound() {
        listOf(newId("rvw"), "rvw_1", newId("prj")).forEach { id ->
            listOf(approve(id), reject(id, "사유")).forEach { response ->
                assertEquals(404, response.statusCode(), id)
                assertTrue(response.body().contains("\"code\":\"REVIEW-004\""), response.body())
            }
        }
    }

    @Test
    @DisplayName("심사자가 아니면 판정하지 못한다. 토큰이 없으면 401, 다른 계정이나 서비스는 403이다")
    fun onlyReviewerDecides() {
        val id = receive()
        val tokens = mapOf(
            null to 401,
            InternalTokens.signAccount(accountType = "CREATOR") to 403,
            InternalTokens.signAccount(accountType = "MEMBER") to 403,
            InternalTokens.sign() to 403,
        )
        tokens.forEach { (token, expected) ->
            assertEquals(expected, send("POST", "/reviews/$id/approval", token).statusCode())
            assertEquals(expected, send("POST", "/reviews/$id/rejection", token, """{"reason":"사유"}""").statusCode())
        }
        assertEquals("REQUESTED", reviewRepository.findById(id).orElseThrow().status)
    }

    // 그 심사의 outbox 행을 넣은 순서대로 읽는다.
    private fun outbox(id: String) =
        jdbcClient.sql("select id from outbox where key = ? order by seq").param(id).query(String::class.java).list()
            .filterNotNull().map { outboxRepository.findById(it).orElseThrow() }

    // 그 심사의 outbox에서 다음 시도 시각이 지날 때까지 기다린다.
    private fun awaitDue(id: String) {
        val wait = outbox(id).maxOf { it.nextAttemptAt }.toEpochMilli() - System.currentTimeMillis() + 50
        if (wait > 0) Thread.sleep(wait)
    }

    private fun approve(id: String, reviewerId: String = REVIEWER_A): HttpResponse<String> =
        send("POST", "/reviews/$id/approval", InternalTokens.signAccount(subject = reviewerId))

    private fun reject(id: String, reason: String, reviewerId: String = REVIEWER_A): HttpResponse<String> =
        send("POST", "/reviews/$id/rejection", InternalTokens.signAccount(subject = reviewerId), """{"reason":"$reason"}""")

    private fun post(path: String, body: String?): HttpResponse<String> =
        send("POST", path, InternalTokens.signAccount(subject = REVIEWER_A), body)

    private fun get(path: String): HttpResponse<String> = send("GET", path, InternalTokens.signAccount())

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
    private fun receive(): String {
        val id = newId("rvw")
        val body = """
            {
              "reviewRequestId": "$id",
              "requestedAt": "2026-12-15T01:02:03Z",
              "snapshot": {
                "projectId": "${newId("prj")}",
                "productCode": "game.one",
                "ownerId": "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "contentVersion": 3,
                "title": "게임 제목",
                "shortDescription": "짧은 소개",
                "thumbnailUrl": "https://example.com/thumb.png",
                "videoUrl": null,
                "content": "본문",
                "price": 12000,
                "currency": "KRW",
                "genres": ["ACTION"],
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
        private const val REVIEWER_A = "usr_cccccccccccccccccccccccccccccccc"
        private const val REVIEWER_B = "usr_dddddddddddddddddddddddddddddddd"
    }
}
