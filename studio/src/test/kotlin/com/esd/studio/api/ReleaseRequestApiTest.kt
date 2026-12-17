package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.storePageBody
import com.esd.studio.storage.ReleaseRequestRepository
import com.esd.studio.storage.ReviewRequestRepository
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.net.http.HttpResponse
import java.util.Base64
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

// 실제 포트에 서버를 띄운다. review와 catalog 자리에는 가짜 서버(FakeReview, FakeCatalog)를 세운다.
// 심사 결과는 review 대신 테스트가 서명한 서비스 토큰으로 보낸다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeReviewConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReleaseRequestApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val releaseRequestRepository: ReleaseRequestRepository,
    @param:Autowired private val reviewRequestRepository: ReviewRequestRepository,
) {
    private val studio = StudioClient(port)

    @BeforeEach
    fun resetFakes() {
        FakeReview.reset()
        FakeCatalog.reset()
    }

    @Test
    @DisplayName("승인된 버전을 출시하면 201이고 COMPLETED로 저장된다. releasedAt은 catalog의 응답 값이다")
    fun releasesApprovedVersion() {
        val (projectId, reviewRequestId) = approvedProject("release-1")

        val response = release(projectId, 3)

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertTrue(Regex("^rel_[0-9a-f]{32}$").matches(id), id)
        assertEquals("COMPLETED", field(response, "status"))
        assertEquals(reviewRequestId, field(response, "reviewRequestId"))
        assertEquals(FakeCatalog.RELEASED_AT, field(response, "releasedAt"))
        assertTrue(response.body().contains("\"contentVersion\":3"), response.body())
        val saved = releaseRequestRepository.findById(id).orElseThrow()
        assertEquals(projectId, saved.projectId)
        assertEquals(reviewRequestId, saved.reviewRequestId)
        assertEquals(3, saved.contentVersion)
        assertEquals("COMPLETED", saved.status)

        // 창작자는 프로젝트 조회로 출시 요청을 확인한다.
        val project = studio.get("/projects/$projectId")
        assertTrue(project.body().contains("\"releaseRequest\":{\"id\":\"$id\",\"status\":\"COMPLETED\""), project.body())
    }

    @Test
    @DisplayName("catalog에는 출시 요청 id와 승인된 심사 요청의 스냅샷을 그대로 보낸다")
    fun sendsApprovedSnapshotToCatalog() {
        val (projectId, reviewRequestId) = approvedProject("release-2")

        val id = field(release(projectId, 3), "id")

        val sent = FakeCatalog.receivedFor(projectId)
        assertEquals(1, sent.size)
        assertEquals("POST", sent[0].method)
        assertEquals("/internal/releases", sent[0].path)
        assertEquals("application/json", sent[0].contentType)
        val snapshot = reviewRequestRepository.findById(reviewRequestId).orElseThrow().snapshot
        assertEquals("""{"releaseRequestId":"$id","snapshot":$snapshot}""", sent[0].body)
    }

    @Test
    @DisplayName("catalog에 보내는 내부 토큰은 studio가 catalog용 키로 서명한 서비스 토큰이다")
    fun signsServiceToken() {
        val (projectId, _) = approvedProject("release-3")

        release(projectId, 3)

        val jwt = SignedJWT.parse(FakeCatalog.receivedFor(projectId).single().token)
        assertEquals(JWSAlgorithm.HS256, jwt.header.algorithm)
        assertEquals("studio-catalog-test-key", jwt.header.keyID)
        assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode("c3R1ZGlvLXRvLWNhdGFsb2ctdGVzdC1rZXktMzJieXRl"))))
        val claims = jwt.jwtClaimsSet
        assertEquals("studio", claims.issuer)
        assertEquals(listOf("catalog"), claims.audience)
        assertNull(claims.subject)
        assertNull(claims.getClaim("account_type"))
    }

    @Test
    @DisplayName("같은 버전을 다시 요청하면 200과 처음 요청이고 catalog를 다시 호출하지 않는다. 동시 요청도 하나만 생긴다")
    fun sameVersionAgainReturnsTheFirst() {
        val (projectId, _) = approvedProject("release-4")
        val first = release(projectId, 3)

        val second = release(projectId, 3)

        assertEquals(200, second.statusCode(), second.body())
        assertEquals(first.body(), second.body())
        assertEquals(1, FakeCatalog.receivedFor(projectId).size)

        val (concurrent, _) = approvedProject("release-5")
        val statuses = ConcurrentLinkedQueue<Int>()
        (1..8).map { Thread.ofVirtual().start { statuses.add(release(concurrent, 3).statusCode()) } }.forEach { it.join() }
        assertEquals(listOf(201) + List(7) { 200 }, statuses.sortedDescending())
        assertEquals(1, releaseRequestRepository.findAll().count { it.projectId == concurrent })
        assertEquals(1, FakeCatalog.receivedFor(concurrent).size)
    }

    @Test
    @DisplayName("지금 버전이 승인되지 않았으면 409 STUDIO-023이고 catalog를 호출하지 않는다")
    fun rejectsWhenCurrentVersionIsNotApproved() {
        // 심사 요청이 없다.
        val projectId = studio.createProject("release-6")
        studio.makeReady(projectId)
        assertProblem(release(projectId, 3), 409, "STUDIO-023")

        // 심사 중이다.
        val reviewRequestId = requestReview(projectId, 3)
        assertProblem(release(projectId, 3), 409, "STUDIO-023")

        // 반려됐다.
        sendResult(reviewRequestId, "REJECTED", "사유")
        assertProblem(release(projectId, 3), 409, "STUDIO-023")

        // 승인된 뒤에 내용을 고쳤다. 승인된 것은 버전 3이고 지금은 4다.
        val (edited, _) = approvedProject("release-7")
        assertEquals(200, studio.put("/projects/$edited/store-page", storePageBody(contentVersion = 3, title = "고친 제목")).statusCode())
        assertProblem(release(edited, 4), 409, "STUDIO-023")

        assertEquals(0, releaseRequestRepository.findAll().count { it.projectId == projectId || it.projectId == edited })
        assertEquals(0, FakeCatalog.receivedFor(projectId).size + FakeCatalog.receivedFor(edited).size)
    }

    @Test
    @DisplayName("같은 버전이 반려된 뒤 다시 심사받아 승인되면 출시할 수 있고, 승인된 요청의 스냅샷이 넘어간다")
    fun releasesWhenSameVersionIsApprovedAfterRejection() {
        val projectId = studio.createProject("release-8")
        studio.makeReady(projectId)
        sendResult(requestReview(projectId, 3), "REJECTED", "사유")
        val approved = requestReview(projectId, 3)
        sendResult(approved, "APPROVED", null)

        val response = release(projectId, 3)

        assertEquals(201, response.statusCode(), response.body())
        assertEquals(approved, field(response, "reviewRequestId"))
    }

    @Test
    @DisplayName("요청의 contentVersion이 지금 버전과 다르면 409 STUDIO-013이다")
    fun rejectsStaleContentVersion() {
        val (projectId, _) = approvedProject("release-9")

        assertProblem(release(projectId, 2), 409, "STUDIO-013")
        assertEquals(0, FakeCatalog.receivedFor(projectId).size)
    }

    @Test
    @DisplayName("catalog가 거절하거나 응답에 releasedAt이 없으면 502 STUDIO-024이고 저장되지 않는다. 다시 요청하면 성공한다")
    fun failsWhenCatalogRejects() {
        val (projectId, _) = approvedProject("release-10")

        listOf(500, 503, 401, 403, 400, 409).forEach { status ->
            FakeCatalog.status = status
            assertProblem(release(projectId, 3), 502, "STUDIO-024")
        }
        FakeCatalog.status = 201
        listOf("{}", """{"releasedAt":null}""", "not-json").forEach { body ->
            FakeCatalog.body = body
            assertProblem(release(projectId, 3), 502, "STUDIO-024")
        }
        assertEquals(0, releaseRequestRepository.findAll().count { it.projectId == projectId })
        assertTrue(studio.get("/projects/$projectId").body().contains(""""releaseRequest":null"""))

        FakeCatalog.reset()
        val retried = release(projectId, 3)

        assertEquals(201, retried.statusCode(), retried.body())
        assertEquals(1, releaseRequestRepository.findAll().count { it.projectId == projectId })
    }

    @Test
    @DisplayName("내용을 고쳐 새 버전이 승인되면 다시 출시할 수 있다. 이전 출시 요청은 남고 프로젝트에는 최근 것이 보인다")
    fun releasesNewVersion() {
        val (projectId, _) = approvedProject("release-11")
        val first = field(release(projectId, 3), "id")
        assertEquals(200, studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 3, title = "고친 제목")).statusCode())
        val reviewRequestId = requestReview(projectId, 4)
        sendResult(reviewRequestId, "APPROVED", null)

        val response = release(projectId, 4)

        assertEquals(201, response.statusCode(), response.body())
        val second = field(response, "id")
        assertFalse(first == second)
        assertEquals(2, releaseRequestRepository.findAll().count { it.projectId == projectId })
        assertTrue(FakeCatalog.receivedFor(second).single().body.contains("고친 제목"))
        val project = studio.get("/projects/$projectId")
        assertTrue(project.body().contains("\"releaseRequest\":{\"id\":\"$second\""), project.body())
    }

    @Test
    @DisplayName("소유자인 창작자만 출시를 요청한다. 다른 창작자는 403 STUDIO-004, 창작자가 아니면 403 STUDIO-002, 없는 프로젝트는 404다")
    fun onlyOwnerCanRelease() {
        val (projectId, _) = approvedProject("release-12")
        val path = "/projects/$projectId/release-requests"
        val body = """{"contentVersion":3}"""

        assertProblem(studio.post(path, body, StudioClient.creatorToken(StudioClient.CREATOR_B)), 403, "STUDIO-004")
        assertProblem(studio.post(path, body, StudioClient.memberToken()), 403, "STUDIO-002")
        assertProblem(studio.post(path, body, InternalTokens.signService()), 403, "STUDIO-002")
        assertEquals(401, studio.post(path, body, null).statusCode())
        assertProblem(release("prj_" + "0".repeat(32), 3), 404, "STUDIO-003")
        assertProblem(studio.post(path, "{}"), 400, "STUDIO-900")
        assertEquals(0, FakeCatalog.receivedFor(projectId).size)
    }

    private fun release(projectId: String, contentVersion: Long): HttpResponse<String> =
        studio.post("/projects/$projectId/release-requests", """{"contentVersion":$contentVersion}""")

    // 준비된 프로젝트를 만들어 버전 3을 승인받고, 프로젝트 id와 승인된 심사 요청 id를 돌려준다.
    private fun approvedProject(productCode: String): Pair<String, String> {
        val projectId = studio.createProject(productCode)
        studio.makeReady(projectId)
        val reviewRequestId = requestReview(projectId, 3)
        sendResult(reviewRequestId, "APPROVED", null)
        return projectId to reviewRequestId
    }

    private fun requestReview(projectId: String, contentVersion: Long): String {
        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":$contentVersion}""")
        assertEquals(201, response.statusCode(), response.body())
        return field(response, "id")
    }

    private fun sendResult(reviewRequestId: String, status: String, reason: String?) {
        val reasonJson = reason?.let { "\"$it\"" } ?: "null"
        val body = """{"reviewRequestId":"$reviewRequestId","status":"$status","decidedAt":"2026-12-16T01:02:03Z","rejectionReason":$reasonJson}"""
        assertEquals(200, studio.post("/internal/review-results", body, InternalTokens.signService()).statusCode())
    }
}
