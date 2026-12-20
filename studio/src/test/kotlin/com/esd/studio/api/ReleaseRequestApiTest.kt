package com.esd.studio.api

import com.esd.outbox.OutboxRelay
import com.esd.outbox.OutboxStore
import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.storePageBody
import com.esd.studio.storage.ReleaseRequestJpaRepository
import com.esd.studio.storage.ReviewRequestJpaRepository
import java.net.http.HttpResponse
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

// 실제 포트에 서버를 띄운다. catalog와 review 자리에는 가짜 consumer(FakeCatalog, FakeReview)를 세운다.
// 가짜 catalog는 출시 요청을 읽고 실제 catalog처럼 결과 이벤트를 발행한다. 심사 결과는 review 대신 테스트가 발행한다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReleaseRequestApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val releaseRequestJpaRepository: ReleaseRequestJpaRepository,
    @param:Autowired private val reviewRequestJpaRepository: ReviewRequestJpaRepository,
    @param:Autowired private val outboxStore: OutboxStore,
    @param:Autowired private val outboxRelay: OutboxRelay,
) {
    private val studio = StudioClient(port)

    @BeforeEach
    fun resetFakes() {
        FakeReview.reset()
        FakeCatalog.reset()
    }

    @Test
    @DisplayName("승인된 버전을 출시하면 201과 REQUESTED다. catalog의 완료 이벤트를 받으면 COMPLETED가 되고 releasedAt은 그 이벤트의 값이다")
    fun releasesApprovedVersion() {
        val (projectId, reviewRequestId) = approvedProject("release-1")

        val response = release(projectId, 3)

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertTrue(Regex("^rel_[0-9a-f]{32}$").matches(id), id)
        // 응답은 출시 결과를 싣지 않는다. 새 요청은 항상 REQUESTED다.
        assertEquals("REQUESTED", field(response, "status"))
        assertEquals(reviewRequestId, field(response, "reviewRequestId"))
        assertTrue(response.body().contains("\"releasedAt\":null"), response.body())
        assertTrue(response.body().contains("\"contentVersion\":3"), response.body())
        // 결과는 출시 요청 조회로 확인한다.
        val completed = studio.get("/projects/$projectId/release-requests/$id")
        assertEquals("COMPLETED", field(completed, "status"))
        assertEquals(FakeCatalog.RELEASED_AT, field(completed, "releasedAt"))
        val saved = releaseRequestJpaRepository.findById(id).orElseThrow()
        assertEquals(projectId, saved.projectId)
        assertEquals(reviewRequestId, saved.reviewRequestId)
        assertEquals(3, saved.contentVersion)
        assertEquals("COMPLETED", saved.status)

        // 창작자는 프로젝트 조회로 출시 요청을 확인한다.
        val project = studio.get("/projects/$projectId")
        assertTrue(project.body().contains("\"releaseRequest\":{\"id\":\"$id\",\"status\":\"COMPLETED\""), project.body())
    }

    @Test
    @DisplayName("출시 요청은 topic studio.release-requested에 발행한다. 본문은 출시 요청 id와 승인된 심사 요청의 스냅샷이고 key는 프로젝트 id다")
    fun publishesApprovedSnapshot() {
        val (projectId, reviewRequestId) = approvedProject("release-2")

        val id = field(release(projectId, 3), "id")

        val sent = FakeCatalog.receivedFor(projectId)
        assertEquals(1, sent.size)
        assertEquals("studio.release-requested", sent[0].topic)
        assertEquals(projectId, sent[0].key)
        assertEquals("RELEASE_REQUEST", sent[0].headers["event-type"])
        val snapshot = reviewRequestJpaRepository.findById(reviewRequestId).orElseThrow().snapshot
        assertEquals("""{"releaseRequestId":"$id","snapshot":$snapshot}""", sent[0].body)
    }

    @Test
    @DisplayName("같은 버전을 다시 요청하면 200과 처음 요청이고 다시 발행하지 않는다. 동시 요청도 요청과 발행이 하나다")
    fun sameVersionAgainReturnsTheFirst() {
        val (projectId, _) = approvedProject("release-4")
        val first = release(projectId, 3)

        val second = release(projectId, 3)

        assertEquals(200, second.statusCode(), second.body())
        assertEquals(field(first, "id"), field(second, "id"))
        assertEquals("COMPLETED", field(second, "status"))
        assertEquals(1, FakeCatalog.receivedFor(projectId).size)

        val (concurrent, _) = approvedProject("release-5")
        val statuses = ConcurrentLinkedQueue<Int>()
        (1..8).map { Thread.ofVirtual().start { statuses.add(release(concurrent, 3).statusCode()) } }.forEach { it.join() }
        assertEquals(listOf(201) + List(7) { 200 }, statuses.sortedDescending())
        assertEquals(1, releaseRequestJpaRepository.findAll().count { it.projectId == concurrent })
        assertEquals(1, FakeCatalog.receivedFor(concurrent).size)
    }

    @Test
    @DisplayName("지금 버전이 승인되지 않았으면 409 STUDIO-023이고 발행하지 않는다")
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

        assertEquals(0, releaseRequestJpaRepository.findAll().count { it.projectId == projectId || it.projectId == edited })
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
    @DisplayName("출시를 요청하면 outbox에 한 행이 남고 바로 발행된다. payload는 발행되는 본문 그대로고 key는 프로젝트 id다")
    fun publishesThroughOutbox() {
        val (projectId, reviewRequestId) = approvedProject("release-outbox-1")

        val id = field(release(projectId, 3), "id")

        // 심사 요청의 행이 같은 key에 먼저 있다.
        val row = outboxStore.findByKey(projectId).single { it.type == "RELEASE_REQUEST" }
        val snapshot = reviewRequestJpaRepository.findById(reviewRequestId).orElseThrow().snapshot
        assertEquals("""{"releaseRequestId":"$id","snapshot":$snapshot}""", row.payload)
        assertEquals(row.payload, FakeCatalog.receivedFor(id).single().body)
        assertEquals(1, row.attempts)
        assertNotNull(row.publishedAt)
    }

    @Test
    @DisplayName("broker에 닿지 못해도 201과 REQUESTED다. outbox에 남아 relay가 발행하면 COMPLETED가 되고 releasedAt이 적힌다")
    fun relayCompletesAfterFailure() {
        val (projectId, _) = approvedProject("release-outbox-2")
        FakeCatalog.failPublish = true

        val response = release(projectId, 3)

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertEquals("REQUESTED", field(response, "status"))
        assertTrue(response.body().contains("\"releasedAt\":null"), response.body())
        val saved = releaseRequestJpaRepository.findById(id).orElseThrow()
        assertEquals("REQUESTED", saved.status)
        assertNull(saved.releasedAt)
        val pending = outboxStore.findByKey(projectId).single { it.type == "RELEASE_REQUEST" }
        assertEquals(1, pending.attempts)
        assertNull(pending.publishedAt)
        assertNull(pending.failedAt)
        // 창작자는 출시 요청 조회와 프로젝트 조회로 상태를 확인한다. 행 잠금이 풀려 있다.
        assertEquals("REQUESTED", field(studio.get("/projects/$projectId/release-requests/$id"), "status"))
        assertTrue(studio.get("/projects/$projectId").body().contains("\"releaseRequest\":{\"id\":\"$id\",\"status\":\"REQUESTED\""))

        FakeCatalog.failPublish = false
        awaitDue(projectId)
        outboxRelay.run()

        val completed = studio.get("/projects/$projectId/release-requests/$id")
        assertEquals(200, completed.statusCode(), completed.body())
        assertEquals("COMPLETED", field(completed, "status"))
        assertEquals(FakeCatalog.RELEASED_AT, field(completed, "releasedAt"))
        assertEquals(1, FakeCatalog.receivedFor(id).size)
        val row = outboxStore.findByKey(projectId).single { it.type == "RELEASE_REQUEST" }
        assertEquals(2, row.attempts)
        assertNotNull(row.publishedAt)
    }

    @Test
    @DisplayName("발행에 실패한 출시를 다시 요청해도 바로 발행하지 않는다. 응답은 200과 REQUESTED고 relay가 발행하면 COMPLETED다")
    fun requestingAgainLeavesDeliveryToRelay() {
        val (projectId, _) = approvedProject("release-outbox-3")
        FakeCatalog.failPublish = true
        val first = release(projectId, 3)
        assertEquals("REQUESTED", field(first, "status"))

        FakeCatalog.failPublish = false
        val again = release(projectId, 3)

        assertEquals(200, again.statusCode(), again.body())
        val id = field(first, "id")
        assertEquals(id, field(again, "id"))
        assertEquals("REQUESTED", field(again, "status"))
        assertEquals(1, outboxStore.findByKey(projectId).single { it.type == "RELEASE_REQUEST" }.attempts)

        awaitDue(projectId)
        outboxRelay.run()
        assertEquals("COMPLETED", field(studio.get("/projects/$projectId/release-requests/$id"), "status"))
        assertEquals(1, releaseRequestJpaRepository.findAll().count { it.projectId == projectId })
    }

    @Test
    @DisplayName("catalog의 거절 이벤트를 받으면 출시 요청은 FAILED가 된다. 그 요청은 다시 발행하지 않고, 같은 버전을 다시 요청하면 새 출시 요청이 생긴다")
    fun rejectedReleaseFails() {
        val (projectId, _) = approvedProject("release-outbox-4")
        FakeCatalog.answer = FakeCatalog.Answer.REJECT

        val response = release(projectId, 3)

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertEquals("REQUESTED", field(response, "status"))
        val saved = releaseRequestJpaRepository.findById(id).orElseThrow()
        assertEquals("FAILED", saved.status)
        assertNull(saved.releasedAt)
        // 발행은 성공한 것이다. 거절은 받는 쪽의 결과다.
        assertNotNull(outboxStore.findByKey(projectId).single { it.type == "RELEASE_REQUEST" }.publishedAt)

        // relay는 발행한 것을 다시 발행하지 않는다. 같은 거절이 다시 와도 그대로다.
        FakeCatalog.answer = FakeCatalog.Answer.COMPLETE
        outboxRelay.run()
        StudioClient.publishReleaseRejected("""{"releaseRequestId":"$id","rejectedAt":"2026-12-17T03:04:05Z","reason":"PRODUCT_CODE_TAKEN"}""", id)
        // 거절된 뒤에 온 완료는 적용하지 않는다.
        StudioClient.publishReleaseCompleted("""{"releaseRequestId":"$id","releasedAt":"2026-12-18T00:00:00Z"}""", id)
        assertEquals(1, FakeCatalog.receivedFor(id).size)
        assertEquals("FAILED", field(studio.get("/projects/$projectId/release-requests/$id"), "status"))

        // 같은 버전을 다시 요청하면 새 id로 출시된다. 거절된 요청은 FAILED로 남는다.
        val again = release(projectId, 3)
        assertEquals(201, again.statusCode(), again.body())
        val newId = field(again, "id")
        assertFalse(id == newId)
        assertEquals("REQUESTED", field(again, "status"))
        assertEquals("COMPLETED", field(studio.get("/projects/$projectId/release-requests/$newId"), "status"))
        assertEquals(1, FakeCatalog.receivedFor(newId).size)
        assertEquals(listOf("COMPLETED", "FAILED"), releaseRequestJpaRepository.findAll().filter { it.projectId == projectId }.map { it.status }.sorted())
        // 그 뒤로는 COMPLETED인 요청을 돌려준다.
        val third = release(projectId, 3)
        assertEquals(200, third.statusCode(), third.body())
        assertEquals(newId, field(third, "id"))
        assertTrue(studio.get("/projects/$projectId").body().contains("\"releaseRequest\":{\"id\":\"$newId\""))
    }

    @Test
    @DisplayName("같은 완료가 다시 와도 처음 값을 그대로 둔다. 완료된 뒤에 온 거절은 적용하지 않는다")
    fun completedReleaseStays() {
        val (projectId, _) = approvedProject("release-outbox-5")
        val id = field(release(projectId, 3), "id")

        StudioClient.publishReleaseCompleted("""{"releaseRequestId":"$id","releasedAt":"2026-12-18T00:00:00Z"}""", id)
        StudioClient.publishReleaseRejected("""{"releaseRequestId":"$id","rejectedAt":"2026-12-18T00:00:00Z","reason":"INVALID_RELEASE"}""", id)

        val response = studio.get("/projects/$projectId/release-requests/$id")
        assertEquals("COMPLETED", field(response, "status"))
        assertEquals(FakeCatalog.RELEASED_AT, field(response, "releasedAt"))
    }

    @Test
    @DisplayName("읽을 수 없는 결과와 모르는 출시 요청의 결과는 넘긴다. 출시 요청은 REQUESTED로 남고 뒤에 온 결과는 그대로 처리한다")
    fun skipsUnreadableResults() {
        val (projectId, _) = approvedProject("release-outbox-6")
        FakeCatalog.answer = FakeCatalog.Answer.NONE
        val id = field(release(projectId, 3), "id")
        val unknown = "rel_" + "0".repeat(32)

        listOf(
            "not-json",
            "{}",
            """{"releaseRequestId":"$id"}""",
            """{"releaseRequestId":"$id","releasedAt":null}""",
            """{"releaseRequestId":"$id","releasedAt":"어제"}""",
            """{"releaseRequestId":"nope","releasedAt":"2026-12-18T00:00:00Z"}""",
            """{"releaseRequestId":"$unknown","releasedAt":"2026-12-18T00:00:00Z"}""",
        ).forEach { StudioClient.publishReleaseCompleted(it, id) }
        listOf("not-json", "{}", """{"releaseRequestId":"nope"}""", """{"releaseRequestId":"$unknown"}""")
            .forEach { StudioClient.publishReleaseRejected(it, id) }

        assertEquals("REQUESTED", field(studio.get("/projects/$projectId/release-requests/$id"), "status"))

        StudioClient.publishReleaseCompleted("""{"releaseRequestId":"$id","releasedAt":"2026-12-18T01:02:03.123456789Z"}""", id)

        val completed = studio.get("/projects/$projectId/release-requests/$id")
        assertEquals("COMPLETED", field(completed, "status"))
        // DB는 마이크로초까지 담는다.
        assertEquals("2026-12-18T01:02:03.123456Z", field(completed, "releasedAt"))
    }

    @Test
    @DisplayName("출시 요청 조회는 소유자만 한다. 없는 id, 모양이 틀린 id, 다른 프로젝트의 id는 404 STUDIO-025다")
    fun getsReleaseRequest() {
        val (projectId, _) = approvedProject("release-get-1")
        val (other, _) = approvedProject("release-get-2")
        val id = field(release(projectId, 3), "id")
        val path = "/projects/$projectId/release-requests/$id"

        val response = studio.get(path)

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(release(projectId, 3).body(), response.body())
        assertProblem(studio.get("/projects/$projectId/release-requests/rel_" + "0".repeat(32)), 404, "STUDIO-025")
        assertProblem(studio.get("/projects/$projectId/release-requests/nope"), 404, "STUDIO-025")
        assertProblem(studio.get("/projects/$other/release-requests/$id"), 404, "STUDIO-025")
        assertProblem(studio.get("/projects/prj_" + "0".repeat(32) + "/release-requests/$id"), 404, "STUDIO-003")
        assertProblem(studio.get(path, StudioClient.creatorToken(StudioClient.CREATOR_B)), 403, "STUDIO-004")
        assertProblem(studio.get(path, StudioClient.memberToken()), 403, "STUDIO-002")
        assertEquals(401, studio.get(path, null).statusCode())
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
        assertEquals(2, releaseRequestJpaRepository.findAll().count { it.projectId == projectId })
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

    // 그 프로젝트의 outbox에서 다음 시도 시각이 지날 때까지 기다린다.
    private fun awaitDue(projectId: String) {
        val wait = outboxStore.findByKey(projectId).maxOf { it.nextAttemptAt }.toEpochMilli() - System.currentTimeMillis() + 50
        if (wait > 0) Thread.sleep(wait)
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
        StudioClient.publishReviewResult(body)
    }
}
