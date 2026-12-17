package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.storePageBody
import com.esd.studio.storage.ReleaseRequestRepository
import com.nimbusds.jwt.SignedJWT
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.jupiter.api.Assertions.assertEquals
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

// 실제 포트에 서버를 띄운다. review와 catalog 자리에는 가짜 서버를 세우고, 심사 결과는 테스트가 review의 토큰으로 보낸다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeReviewConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReleaseRequestApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val releaseRequestRepository: ReleaseRequestRepository,
) {
    private val studio = StudioClient(port)

    @BeforeEach
    fun resetFakes() {
        FakeReview.reset()
        FakeCatalog.reset()
    }

    @Test
    @DisplayName("승인된 버전을 출시하면 201 COMPLETED이고, 승인된 스냅샷을 studio의 서비스 토큰으로 catalog에 보낸다")
    fun releasesApprovedVersion() {
        val (projectId, reviewRequestId) = approvedProject("release-1")

        val response = release(projectId, 3)

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertTrue(id.matches(Regex("^rel_[0-9a-f]{32}$")), id)
        assertEquals("COMPLETED", field(response, "status"))
        assertEquals(FakeCatalog.RELEASED_AT, field(response, "releasedAt"))
        assertTrue(response.body().contains("\"contentVersion\":3"), response.body())
        val stored = releaseRequestRepository.findById(id).orElseThrow()
        assertEquals(reviewRequestId, stored.reviewRequestId)

        val sent = FakeCatalog.receivedFor(projectId).single()
        assertEquals("POST", sent.method)
        assertEquals("/internal/releases", sent.path)
        assertTrue(sent.body.contains("\"releaseRequestId\":\"$id\""), sent.body)
        assertTrue(sent.body.contains("\"productCode\":\"release-1\""), sent.body)
        assertTrue(sent.body.contains("\"contentVersion\":3"), sent.body)
        val claims = SignedJWT.parse(sent.token).jwtClaimsSet
        assertEquals("studio", claims.issuer)
        assertEquals(listOf("catalog"), claims.audience)
        assertNull(claims.subject)

        // 프로젝트 조회에 출시 요청이 실린다.
        val project = studio.get("/projects/$projectId")
        assertTrue(project.body().contains("\"releaseRequest\":{\"id\":\"$id\",\"status\":\"COMPLETED\""), project.body())
    }

    @Test
    @DisplayName("같은 버전을 다시 요청하면 200으로 기존 출시 요청을 답하고 catalog를 다시 호출하지 않는다")
    fun releasingAgainReturnsExisting() {
        val (projectId, _) = approvedProject("release-2")
        val first = release(projectId, 3)

        val second = release(projectId, 3)

        assertEquals(200, second.statusCode(), second.body())
        assertEquals(first.body(), second.body())
        assertEquals(1, FakeCatalog.receivedFor(projectId).size)
    }

    @Test
    @DisplayName("동시에 요청해도 출시 요청은 하나이고 catalog 호출도 한 번이다")
    fun concurrentRequestsCreateOne() {
        val (projectId, _) = approvedProject("release-3")

        val statuses = ConcurrentLinkedQueue<Int>()
        val threads = (1..6).map { Thread.ofVirtual().start { statuses.add(release(projectId, 3).statusCode()) } }
        threads.forEach { it.join() }

        assertEquals(1, statuses.count { it == 201 }, statuses.toString())
        assertEquals(5, statuses.count { it == 200 }, statuses.toString())
        assertEquals(1, FakeCatalog.receivedFor(projectId).size)
    }

    @Test
    @DisplayName("지금 버전이 승인되지 않았으면 409 STUDIO-023이고 catalog를 호출하지 않는다")
    fun rejectsWhenNotApproved() {
        // 심사 요청 전.
        val notRequested = studio.createProject("release-4a")
        studio.makeReady(notRequested)
        assertProblem(release(notRequested, 3), 409, "STUDIO-023")

        // 심사 중.
        val (pending, pendingReview) = requestedProject("release-4b")
        assertProblem(release(pending, 3), 409, "STUDIO-023")

        // 반려.
        sendResult(pendingReview, "REJECTED", "사유")
        assertProblem(release(pending, 3), 409, "STUDIO-023")

        // 승인 뒤에 내용을 고쳤다.
        val (edited, _) = approvedProject("release-4c")
        assertEquals(200, studio.put("/projects/$edited/store-page", storePageBody(contentVersion = 3, title = "고친 제목")).statusCode())
        assertProblem(release(edited, 4), 409, "STUDIO-023")

        assertEquals(0, FakeCatalog.received.size)
        assertEquals(0, releaseRequestRepository.findAll().count { it.projectId in listOf(notRequested, pending, edited) })
    }

    @Test
    @DisplayName("새 버전을 다시 승인받으면 그 버전도 출시할 수 있다. 프로젝트 조회에는 가장 높은 버전의 출시가 실린다")
    fun releasesNewVersionAfterNewApproval() {
        val (projectId, _) = approvedProject("release-5")
        release(projectId, 3)
        assertEquals(200, studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 3, title = "고친 제목")).statusCode())
        val review = studio.post("/projects/$projectId/review-requests", """{"contentVersion":4}""")
        assertEquals(201, review.statusCode(), review.body())
        sendResult(field(review, "id"), "APPROVED", null)

        val response = release(projectId, 4)

        assertEquals(201, response.statusCode(), response.body())
        assertEquals(2, FakeCatalog.receivedFor(projectId).size)
        assertTrue(FakeCatalog.receivedFor(projectId).last().body.contains("\"title\":\"고친 제목\""))
        val project = studio.get("/projects/$projectId")
        assertTrue(project.body().contains("\"releaseRequest\":{\"id\":\"${field(response, "id")}\""), project.body())
    }

    @Test
    @DisplayName("catalog가 거절하거나 응답하지 못하면 502 STUDIO-024이고 출시 요청은 저장되지 않는다. 다시 요청하면 된다")
    fun failsWhenCatalogRejects() {
        val (projectId, _) = approvedProject("release-6")
        FakeCatalog.status = 500

        assertProblem(release(projectId, 3), 502, "STUDIO-024")
        assertEquals(0, releaseRequestRepository.findAll().count { it.projectId == projectId })

        FakeCatalog.status = 201
        assertEquals(201, release(projectId, 3).statusCode())
    }

    @Test
    @DisplayName("버전이 다르면 409 STUDIO-013, 남의 프로젝트면 403, 창작자가 아니면 403, 토큰이 없으면 401이다")
    fun rejectsInvalidCallers() {
        val (projectId, _) = approvedProject("release-7")

        assertProblem(release(projectId, 2), 409, "STUDIO-013")
        assertProblem(release(projectId, 3, StudioClient.creatorToken(StudioClient.CREATOR_B)), 403, "STUDIO-004")
        assertProblem(release(projectId, 3, StudioClient.memberToken()), 403, "STUDIO-002")
        assertProblem(release(projectId, 3, null), 401, "STUDIO-001")
        assertEquals(0, FakeCatalog.received.size)
    }

    private fun release(projectId: String, contentVersion: Long, token: String? = StudioClient.creatorToken()) =
        studio.post("/projects/$projectId/release-requests", """{"contentVersion":$contentVersion}""", token)

    // 심사를 요청한 프로젝트. 버전은 3이다.
    private fun requestedProject(productCode: String): Pair<String, String> {
        val projectId = studio.createProject(productCode)
        studio.makeReady(projectId)
        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
        assertEquals(201, response.statusCode(), response.body())
        return projectId to field(response, "id")
    }

    // 버전 3이 승인된 프로젝트.
    private fun approvedProject(productCode: String): Pair<String, String> {
        val (projectId, reviewRequestId) = requestedProject(productCode)
        sendResult(reviewRequestId, "APPROVED", null)
        return projectId to reviewRequestId
    }

    private fun sendResult(reviewRequestId: String, status: String, reason: String?) {
        val reasonJson = reason?.let { "\"$it\"" } ?: "null"
        val body = """{"reviewRequestId":"$reviewRequestId","status":"$status","decidedAt":"2026-12-16T01:02:03Z","rejectionReason":$reasonJson}"""
        assertEquals(200, studio.post("/internal/review-results", body, InternalTokens.signService()).statusCode())
    }
}
