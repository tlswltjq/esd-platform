package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.TestKafka
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.storePageBody
import com.esd.studio.storage.ReviewRequestJpaRepository
import java.time.Instant
import java.util.UUID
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

// 실제 포트에 서버를 띄우고, review 대신 테스트가 심사 결과를 Kafka topic review.review-decided에 발행한다.
// 심사 요청을 읽는 review 자리에는 가짜 consumer(FakeReview)를 세운다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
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
    @DisplayName("review가 승인을 발행하면 심사 요청이 APPROVED가 되고 판정 시각이 남는다")
    fun receivesApproval() {
        val (projectId, id) = requestReview("result-1")

        sendResult(approval(id))

        val stored = reviewRequestJpaRepository.findById(id).orElseThrow()
        assertEquals("APPROVED", stored.status)
        assertEquals(Instant.parse(DECIDED_AT), stored.decidedAt)
        assertNull(stored.rejectionReason)

        // 창작자가 프로젝트를 읽으면 결과가 보인다.
        val project = studio.get("/projects/$projectId")
        assertTrue(project.body().contains("\"status\":\"APPROVED\""), project.body())
    }

    @Test
    @DisplayName("review가 반려를 발행하면 REJECTED가 되고, 창작자가 사유를 볼 수 있다")
    fun receivesRejection() {
        val (projectId, id) = requestReview("result-2")

        sendResult(rejection(id, "썸네일이 본문과 맞지 않습니다."))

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
    @DisplayName("같은 결과를 다시 받으면 처음 것이 그대로다(at-least-once). 여러 번 와도 같다")
    fun sameResultAgainKeepsTheFirst() {
        val (_, id) = requestReview("result-4")
        sendResult(rejection(id, "처음 사유"))

        sendResult(rejection(id, "바뀐 사유", decidedAt = "2026-12-17T00:00:00Z"))

        val stored = reviewRequestJpaRepository.findById(id).orElseThrow()
        assertEquals("처음 사유", stored.rejectionReason)
        assertEquals(Instant.parse(DECIDED_AT), stored.decidedAt)

        val (_, repeated) = requestReview("result-5")
        repeat(8) { sendResult(approval(repeated)) }
        assertEquals("APPROVED", reviewRequestJpaRepository.findById(repeated).orElseThrow().status)
    }

    @Test
    @DisplayName("이미 남은 결과와 다른 결과는 넘긴다. 바뀌지 않는다")
    fun differentResultIsSkipped() {
        val (_, id) = requestReview("result-6")
        sendResult(approval(id))

        sendResult(rejection(id, "뒤늦은 반려"))

        val stored = reviewRequestJpaRepository.findById(id).orElseThrow()
        assertEquals("APPROVED", stored.status)
        assertNull(stored.rejectionReason)
    }

    @Test
    @DisplayName("받아들일 수 없는 결과(없는 요청, 틀린 값, 깨진 본문)는 넘기고, 뒤에 온 결과를 계속 읽는다")
    fun skipsUnacceptableResults() {
        val (_, id) = requestReview("result-7")
        val bodies = mapOf(
            "없는 심사 요청" to approval(newReviewId()),
            "id의 모양이 틀림" to approval("rvw_1"),
            "모르는 상태" to result(id, "DONE", null),
            "REQUESTED로 되돌림" to result(id, "REQUESTED", null),
            "사유 없는 반려" to result(id, "REJECTED", null),
            "빈 사유의 반려" to result(id, "REJECTED", "  "),
            "2001자 사유" to result(id, "REJECTED", "가".repeat(2001)),
            "사유가 있는 승인" to result(id, "APPROVED", "좋아요"),
            "깨진 JSON" to "{",
            "빠진 필드" to """{"reviewRequestId":"$id"}""",
            "읽을 수 없는 판정 시각" to """{"reviewRequestId":"$id","status":"APPROVED","decidedAt":"어제"}""",
        )
        bodies.forEach { (case, body) ->
            // 넘긴 메시지도 읽은 것으로 센다. 읽지 못하고 멈추면 sendResult가 실패한다.
            sendResult(body)
            assertEquals("REQUESTED", reviewRequestJpaRepository.findById(id).orElseThrow().status, case)
        }

        // 넘긴 뒤에도 다음 결과를 읽는다.
        sendResult(approval(id))
        assertEquals("APPROVED", reviewRequestJpaRepository.findById(id).orElseThrow().status)
        // 넘긴 결과는 dead letter topic에 본문 그대로 남는다.
        val dead = TestKafka.read("review.review-decided.dlt").map { it.value() }
        assertTrue(dead.containsAll(bodies.values), dead.toString())
    }

    @Test
    @DisplayName("HTTP로 결과를 받던 경로는 없다. review의 서비스 토큰으로 호출해도 403이고 요청은 그대로다")
    fun httpPathIsGone() {
        val (_, id) = requestReview("result-9")

        assertProblem(studio.post("/internal/review-results", approval(id), InternalTokens.signService()), 403, "STUDIO-002")
        assertEquals(401, studio.post("/internal/review-results", approval(id), null).statusCode())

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

    // review 대신 결과를 발행하고 studio가 읽을 때까지 기다린다.
    private fun sendResult(body: String) = StudioClient.publishReviewResult(body)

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
