package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.storePageBody
import com.esd.studio.storage.ReviewRequestJpaRepository
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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

// 실제 포트에 서버를 띄우고, review 대신 테스트가 서명한 서비스 토큰으로 심사 결과를 알린다.
// 심사 요청을 만들 때 studio가 부르는 review 자리에는 가짜 서버(FakeReview)를 세운다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeReviewConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReviewResultApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val reviewRequestJpaRepository: ReviewRequestJpaRepository,
) {
    private val studio = StudioClient(port)

    @BeforeEach
    fun resetFakeReview() {
        FakeReview.reset()
    }

    @Test
    @DisplayName("review가 승인을 알리면 심사 요청이 APPROVED가 되고 판정 시각이 남는다")
    fun receivesApproval() {
        val (projectId, id) = requestReview("result-1")

        val response = sendResult(approval(id))

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(id, field(response, "id"))
        assertEquals("APPROVED", field(response, "status"))
        assertEquals(DECIDED_AT, field(response, "decidedAt"))
        assertTrue(response.body().contains("\"rejectionReason\":null"), response.body())
        val stored = reviewRequestJpaRepository.findById(id).orElseThrow()
        assertEquals("APPROVED", stored.status)
        assertNull(stored.rejectionReason)

        // 창작자가 프로젝트를 읽으면 결과가 보인다.
        val project = studio.get("/projects/$projectId")
        assertTrue(project.body().contains("\"status\":\"APPROVED\""), project.body())
    }

    @Test
    @DisplayName("review가 반려를 알리면 REJECTED가 되고, 창작자가 사유를 볼 수 있다")
    fun receivesRejection() {
        val (projectId, id) = requestReview("result-2")

        val response = sendResult(rejection(id, "썸네일이 본문과 맞지 않습니다."))

        assertEquals(200, response.statusCode(), response.body())
        assertEquals("REJECTED", field(response, "status"))
        val project = studio.get("/projects/$projectId")
        assertTrue(project.body().contains("\"status\":\"REJECTED\""), project.body())
        assertEquals("썸네일이 본문과 맞지 않습니다.", field(project, "rejectionReason"))
        assertEquals(DECIDED_AT, field(project, "decidedAt"))
    }

    @Test
    @DisplayName("결과가 나오면 내용을 고쳐 다시 심사를 요청할 수 있다. 이전 요청과 결과는 그대로 남는다")
    fun canRequestAgainAfterResult() {
        val (projectId, first) = requestReview("result-3")
        // 결과 전에는 내용을 고치면 다시 요청하지 못한다.
        assertEquals(200, studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 3, title = "고친 제목")).statusCode())
        assertProblem(studio.post("/projects/$projectId/review-requests", """{"contentVersion":4}"""), 409, "STUDIO-017")

        sendResult(rejection(first, "사유"))
        val again = studio.post("/projects/$projectId/review-requests", """{"contentVersion":4}""")

        assertEquals(201, again.statusCode(), again.body())
        val second = field(again, "id")
        assertFalse(first == second)
        assertEquals("REQUESTED", field(again, "status"))
        assertEquals("REJECTED", reviewRequestJpaRepository.findById(first).orElseThrow().status)
        assertTrue(reviewRequestJpaRepository.findById(second).orElseThrow().snapshot.contains("고친 제목"))
        // 새 요청도 review에 넘어갔다.
        assertEquals(1, FakeReview.receivedFor(second).size)
    }

    @Test
    @DisplayName("같은 결과를 다시 받으면 200이고 처음 것이 그대로다. 동시에 와도 같다")
    fun sameResultAgainKeepsTheFirst() {
        val (_, id) = requestReview("result-4")
        val first = sendResult(rejection(id, "처음 사유"))

        val second = sendResult(rejection(id, "바뀐 사유", decidedAt = "2026-12-17T00:00:00Z"))

        assertEquals(200, second.statusCode(), second.body())
        assertEquals(first.body(), second.body())
        assertEquals("처음 사유", reviewRequestJpaRepository.findById(id).orElseThrow().rejectionReason)

        val (_, concurrent) = requestReview("result-5")
        val statuses = ConcurrentLinkedQueue<Int>()
        (1..8).map { Thread.ofVirtual().start { statuses.add(sendResult(approval(concurrent)).statusCode()) } }.forEach { it.join() }
        assertEquals(List(8) { 200 }, statuses.toList())
        assertEquals("APPROVED", reviewRequestJpaRepository.findById(concurrent).orElseThrow().status)
    }

    @Test
    @DisplayName("이미 남은 결과와 다른 결과를 받으면 409 STUDIO-021이고 바뀌지 않는다")
    fun differentResultIsRejected() {
        val (_, id) = requestReview("result-6")
        sendResult(approval(id))

        val response = sendResult(rejection(id, "뒤늦은 반려"))

        assertProblem(response, 409, "STUDIO-021")
        val stored = reviewRequestJpaRepository.findById(id).orElseThrow()
        assertEquals("APPROVED", stored.status)
        assertNull(stored.rejectionReason)
    }

    @Test
    @DisplayName("없는 심사 요청이나 id의 모양이 틀린 결과는 404 STUDIO-020이다")
    fun unknownReviewRequestIsNotFound() {
        listOf(newReviewId(), "rvw_1", "prj_" + "a".repeat(32)).forEach { id ->
            val response = sendResult(approval(id))

            assertProblem(response, 404, "STUDIO-020")
            assertFalse(response.body().contains(id), response.body())
        }
    }

    @Test
    @DisplayName("결과의 값이 틀리면 400 STUDIO-022이고 요청은 REQUESTED로 남는다")
    fun rejectsInvalidResult() {
        val (_, id) = requestReview("result-7")
        val bodies = mapOf(
            "모르는 상태" to result(id, "DONE", null),
            "REQUESTED로 되돌림" to result(id, "REQUESTED", null),
            "사유 없는 반려" to result(id, "REJECTED", null),
            "빈 사유의 반려" to result(id, "REJECTED", "  "),
            "2001자 사유" to result(id, "REJECTED", "가".repeat(2001)),
            "사유가 있는 승인" to result(id, "APPROVED", "좋아요"),
        )
        bodies.forEach { (case, body) ->
            assertProblem(sendResult(body), 400, "STUDIO-022")
            assertEquals("REQUESTED", reviewRequestJpaRepository.findById(id).orElseThrow().status, case)
        }
    }

    @Test
    @DisplayName("본문이 깨졌거나 필드가 빠지면 400 STUDIO-900이다")
    fun rejectsBrokenBody() {
        val (_, id) = requestReview("result-8")

        listOf("{", """{"reviewRequestId":"$id"}""", """{"reviewRequestId":"$id","status":"APPROVED","decidedAt":"어제"}""").forEach { body ->
            assertProblem(sendResult(body), 400, "STUDIO-900")
        }
        assertEquals("REQUESTED", reviewRequestJpaRepository.findById(id).orElseThrow().status)
    }

    @Test
    @DisplayName("review만 결과를 알릴 수 있다. 토큰이 없으면 401, 다른 서비스나 계정은 403이다")
    fun onlyReviewCanSendResult() {
        val (_, id) = requestReview("result-9")
        val tokens = mapOf(
            null to 401,
            "not-a-jwt" to 401,
            InternalTokens.signService(kid = InternalTokens.KID_1, key = InternalTokens.KEY_1) to 401,
            InternalTokens.signService(issuer = "catalog", kid = InternalTokens.CATALOG_KID, key = InternalTokens.CATALOG_KEY) to 403,
            StudioClient.creatorToken() to 403,
            InternalTokens.sign(accountType = "REVIEWER") to 403,
        )
        tokens.forEach { (token, expected) ->
            val response = studio.post("/internal/review-results", approval(id), token)

            assertEquals(expected, response.statusCode(), response.body())
        }
        assertEquals("REQUESTED", reviewRequestJpaRepository.findById(id).orElseThrow().status)
    }

    @Test
    @DisplayName("review는 창작자의 경로를 쓰지 못한다 (403)")
    fun reviewCannotUseCreatorPaths() {
        val (projectId, _) = requestReview("result-10")

        assertProblem(studio.get("/projects/$projectId", InternalTokens.signService()), 403, "STUDIO-002")
        assertProblem(studio.get("/projects", InternalTokens.signService()), 403, "STUDIO-002")
    }

    // 준비된 프로젝트를 만들어 심사를 요청하고, 프로젝트 id와 심사 요청 id를 돌려준다.
    private fun requestReview(productCode: String): Pair<String, String> {
        val projectId = studio.createProject(productCode)
        studio.makeReady(projectId)
        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
        assertEquals(201, response.statusCode(), response.body())
        return projectId to field(response, "id")
    }

    private fun sendResult(body: String) = studio.post("/internal/review-results", body, InternalTokens.signService())

    private fun approval(id: String): String = result(id, "APPROVED", null)

    private fun rejection(id: String, reason: String, decidedAt: String = DECIDED_AT): String = result(id, "REJECTED", reason, decidedAt)

    private fun result(id: String, status: String, reason: String?, decidedAt: String = DECIDED_AT): String {
        val reasonJson = reason?.let { "\"$it\"" } ?: "null"
        return """{"reviewRequestId":"$id","status":"$status","decidedAt":"$decidedAt","rejectionReason":$reasonJson}"""
    }

    private fun newReviewId(): String = "rvw_" + UUID.randomUUID().toString().replace("-", "")

    companion object {
        private const val DECIDED_AT = "2026-12-16T01:02:03.123456Z"
    }
}
