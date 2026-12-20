package com.esd.studio.api

import com.esd.outbox.OutboxRelay
import com.esd.outbox.OutboxStore
import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.buildBody
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.storePageBody
import com.esd.studio.storage.ReviewRequestJpaRepository
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertEquals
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

// 실제 포트에 서버를 띄우고 HTTP로 심사를 요청한다. review 자리에는 가짜 consumer(FakeReview)를 세운다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReviewRequestApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val reviewRequestJpaRepository: ReviewRequestJpaRepository,
    @param:Autowired private val outboxStore: OutboxStore,
    @param:Autowired private val outboxRelay: OutboxRelay,
) {
    private val studio = StudioClient(port)

    @BeforeEach
    fun resetFakeReview() {
        FakeReview.reset()
    }

    @Test
    @DisplayName("준비된 프로젝트로 심사를 요청하면 REQUESTED 요청이 생기고, 그 시점의 내용이 스냅샷으로 저장된다")
    fun requestsReview() {
        val projectId = studio.createProject("review-1")
        studio.makeReady(projectId)

        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertTrue(id.matches(Regex("^rvw_[0-9a-f]{32}$")), id)
        assertEquals("REQUESTED", field(response, "status"))
        assertTrue(response.body().contains(""""contentVersion":3"""), response.body())

        val saved = reviewRequestJpaRepository.findById(id).orElseThrow()
        val buildId = saved.buildId
        assertEquals(
            """{"projectId":"$projectId","productCode":"review-1","ownerId":"${StudioClient.CREATOR_A}","contentVersion":3,""" +
                """"title":"내 게임","shortDescription":"짧은 소개","thumbnailUrl":"https://cdn.example.com/thumb.png","videoUrl":null,""" +
                """"content":"본문","price":12000,"currency":"KRW","genres":["ACTION","RPG"],"buildId":"$buildId",""" +
                """"buildVersion":"1.0.0","buildFileName":"game.zip","buildFileSize":1024,"buildChecksum":"${"a".repeat(64)}"}""",
            saved.snapshot,
        )
        // 프로젝트를 읽으면 최근 심사 요청이 함께 보인다.
        assertTrue(studio.get("/projects/$projectId").body().contains(""""reviewRequest":{"id":"$id","status":"REQUESTED","contentVersion":3,"""))
    }

    @Test
    @DisplayName("새 심사 요청은 topic studio.review-requested에 한 번 발행한다. key는 프로젝트 id, 본문은 요청 id, 요청 시각, 저장한 것과 같은 스냅샷이다")
    fun sendsNewRequestToReview() {
        val projectId = studio.createProject("review-send-1")
        studio.makeReady(projectId)

        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        val saved = reviewRequestJpaRepository.findById(id).orElseThrow()
        val sent = FakeReview.receivedFor(id)
        assertEquals(1, sent.size)
        assertEquals("studio.review-requested", sent[0].topic)
        assertEquals(projectId, sent[0].key)
        assertEquals("REVIEW_REQUEST", sent[0].headers["event-type"])
        assertEquals(outboxStore.findByKey(projectId).single().id, sent[0].headers["event-id"])
        assertEquals(
            """{"reviewRequestId":"$id","requestedAt":"${saved.createdAt}","snapshot":${saved.snapshot}}""",
            sent[0].body,
        )
    }

    @Test
    @DisplayName("심사를 요청하면 outbox에 한 행이 남고, 바로 전달돼 발행된 것으로 적힌다. key는 프로젝트 id다")
    fun publishesThroughOutbox() {
        val projectId = studio.createProject("review-outbox-1")
        studio.makeReady(projectId)

        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        val row = outboxStore.findByKey(projectId).single()
        assertEquals("REVIEW_REQUEST", row.type)
        assertEquals(1, row.attempts)
        assertNotNull(row.publishedAt)
        assertNull(row.failedAt)
        // 발행한 본문은 outbox에 저장한 payload 그대로다.
        assertEquals(row.payload, FakeReview.receivedFor(field(response, "id")).single().body)
    }

    @Test
    @DisplayName("발행에 실패해도 심사 요청은 저장되고 201이다. relay가 다시 발행한다")
    fun relayDeliversAfterFailure() {
        val projectId = studio.createProject("review-outbox-2")
        studio.makeReady(projectId)
        FakeReview.failPublish = true

        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertEquals("REQUESTED", reviewRequestJpaRepository.findById(id).orElseThrow().status)
        val pending = outboxStore.findByKey(projectId).single()
        assertEquals(1, pending.attempts)
        assertNull(pending.publishedAt)
        assertNull(pending.failedAt)
        assertTrue(pending.nextAttemptAt.isAfter(pending.createdAt))

        // 다음 시도 시각 전에는 relay가 집지 않는다.
        FakeReview.failPublish = false
        outboxRelay.run()
        assertEquals(0, FakeReview.receivedFor(id).size)

        awaitDue(projectId)
        outboxRelay.run()

        val published = outboxStore.findByKey(projectId).single()
        assertEquals(2, published.attempts)
        assertNotNull(published.publishedAt)
        assertEquals(published.payload, FakeReview.receivedFor(id).single().body)
        // 행 잠금이 풀려 있다. 프로젝트를 읽을 수 있고 심사 요청이 보인다.
        val project = studio.get("/projects/$projectId")
        assertEquals(200, project.statusCode(), project.body())
        assertTrue(project.body().contains("\"status\":\"REQUESTED\""), project.body())
    }

    @Test
    @DisplayName("발행에 실패한 심사 요청을 다시 요청해도 바로 발행하지 않는다. 200이고 남은 것은 relay가 발행한다")
    fun requestingAgainLeavesDeliveryToRelay() {
        val projectId = studio.createProject("review-outbox-3")
        studio.makeReady(projectId)
        FakeReview.failPublish = true
        val first = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
        assertEquals(201, first.statusCode(), first.body())

        FakeReview.failPublish = false
        val again = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertEquals(200, again.statusCode(), again.body())
        assertEquals(first.body(), again.body())
        assertEquals(1, outboxStore.findByKey(projectId).single().attempts)
        assertEquals(0, FakeReview.receivedFor(field(first, "id")).size)

        awaitDue(projectId)
        outboxRelay.run()
        val row = outboxStore.findByKey(projectId).single()
        assertEquals(2, row.attempts)
        assertNotNull(row.publishedAt)
        assertEquals(1, FakeReview.receivedFor(field(first, "id")).size)
    }

    @Test
    @DisplayName("review가 거절을 발행하면 심사 요청은 FAILED가 된다. 다시 요청하면 새 심사 요청이 생긴다")
    fun rejectedRequestFails() {
        val projectId = studio.createProject("review-outbox-4")
        studio.makeReady(projectId)
        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        // 응답은 전달 결과를 싣지 않는다. 발행은 됐다.
        assertEquals("REQUESTED", field(response, "status"))
        assertNotNull(outboxStore.findByKey(projectId).single().publishedAt)

        StudioClient.publishReviewRequestRejected("""{"reviewRequestId":"$id","reason":"INVALID_REVIEW_REQUEST"}""", id)

        assertEquals("FAILED", reviewRequestJpaRepository.findById(id).orElseThrow().status)
        assertTrue(studio.get("/projects/$projectId").body().contains("\"reviewRequest\":{\"id\":\"$id\",\"status\":\"FAILED\""))

        // 같은 거절이 다시 와도 그대로다(at-least-once).
        StudioClient.publishReviewRequestRejected("""{"reviewRequestId":"$id","reason":"INVALID_REVIEW_REQUEST"}""", id)
        assertEquals("FAILED", reviewRequestJpaRepository.findById(id).orElseThrow().status)

        // 같은 내용으로 다시 요청하면 새 id의 심사 요청이 생기고 발행된다. 거절된 요청은 FAILED로 남는다.
        val again = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
        assertEquals(201, again.statusCode(), again.body())
        val newId = field(again, "id")
        assertTrue(id != newId)
        assertEquals("REQUESTED", field(again, "status"))
        assertEquals(1, FakeReview.receivedFor(newId).size)
        assertEquals(listOf("FAILED", "REQUESTED"), reviewRequestJpaRepository.findAll().filter { it.projectId == projectId }.map { it.status }.sorted())
    }

    @Test
    @DisplayName("받아들일 수 없는 거절(깨진 본문, id가 아닌 값, 없는 요청, 이미 결과가 남은 요청)은 넘기고, 뒤에 온 거절을 계속 읽는다")
    fun skipsUnacceptableRejections() {
        val decidedProject = studio.createProject("review-outbox-5")
        studio.makeReady(decidedProject)
        val decided = field(studio.post("/projects/$decidedProject/review-requests", """{"contentVersion":3}"""), "id")
        StudioClient.publishReviewResult("""{"reviewRequestId":"$decided","status":"APPROVED","decidedAt":"2026-12-16T01:02:03Z","rejectionReason":null}""")
        val projectId = studio.createProject("review-outbox-6")
        studio.makeReady(projectId)
        val id = field(studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}"""), "id")

        listOf(
            "{",
            """{"reason":"INVALID_REVIEW_REQUEST"}""",
            """{"reviewRequestId":"rvw_1"}""",
            """{"reviewRequestId":"rvw_${"0".repeat(32)}"}""",
            """{"reviewRequestId":"$decided"}""",
        ).forEach { StudioClient.publishReviewRequestRejected(it) }

        // 이미 승인된 요청은 바뀌지 않는다.
        assertEquals("APPROVED", reviewRequestJpaRepository.findById(decided).orElseThrow().status)
        assertEquals("REQUESTED", reviewRequestJpaRepository.findById(id).orElseThrow().status)

        StudioClient.publishReviewRequestRejected("""{"reviewRequestId":"$id"}""", id)
        assertEquals("FAILED", reviewRequestJpaRepository.findById(id).orElseThrow().status)
    }

    @Test
    @DisplayName("같은 내용으로 다시 요청하면 새로 만들지 않고 진행 중인 요청을 돌려준다 (200)")
    fun returnsActiveRequestForSameContent() {
        val projectId = studio.createProject("review-2")
        studio.makeReady(projectId)
        val first = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        val again = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertEquals(200, again.statusCode(), again.body())
        assertEquals(first.body(), again.body())
        // 이미 있는 요청은 다시 발행하지 않는다.
        assertEquals(1, FakeReview.receivedFor(field(first, "id")).size)
        assertEquals(1, reviewRequestJpaRepository.findAll().count { it.projectId == projectId })
    }

    @Test
    @DisplayName("요청 뒤에 내용을 고쳐도 스냅샷은 그대로이고, 이전 내용의 심사가 진행 중이면 새로 요청하지 못한다 (409)")
    fun keepsSnapshotAndBlocksNewRequestWhileInProgress() {
        val projectId = studio.createProject("review-3")
        studio.makeReady(projectId)
        val id = field(studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}"""), "id")
        val before = reviewRequestJpaRepository.findById(id).orElseThrow().snapshot

        assertEquals(200, studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 3, title = "고친 제목")).statusCode())
        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":4}""")

        assertProblem(response, 409, "STUDIO-017")
        assertEquals(before, reviewRequestJpaRepository.findById(id).orElseThrow().snapshot)
        assertTrue(before.contains(""""title":"내 게임""""), before)
    }

    @Test
    @DisplayName("채워지지 않은 것이 있으면 요청하지 못한다 (409)")
    fun rejectsWhenNotReady() {
        // 만든 직후: 소개, 본문, 썸네일, 장르, 빌드가 없다.
        val empty = studio.createProject("review-4")
        assertProblem(studio.post("/projects/$empty/review-requests", """{"contentVersion":1}"""), 409, "STUDIO-016")

        // 스토어 페이지는 채웠지만 빌드가 없다.
        val noBuild = studio.createProject("review-5")
        studio.put("/projects/$noBuild/store-page", storePageBody(contentVersion = 1))
        assertProblem(studio.post("/projects/$noBuild/review-requests", """{"contentVersion":2}"""), 409, "STUDIO-016")

        // 빌드는 있지만 장르가 없다.
        val noGenre = studio.createProject("review-6")
        studio.put("/projects/$noGenre/store-page", storePageBody(contentVersion = 1, genres = emptyList()))
        studio.post("/projects/$noGenre/builds", buildBody("1.0.0"))
        assertProblem(studio.post("/projects/$noGenre/review-requests", """{"contentVersion":3}"""), 409, "STUDIO-016")

        assertEquals(0, reviewRequestJpaRepository.findAll().count { it.projectId in setOf(empty, noBuild, noGenre) })
        // 요청이 성립하지 않으면 발행하지 않는다.
        assertEquals(0, FakeReview.received.size)
    }

    @Test
    @DisplayName("내가 본 버전이 지금 버전과 다르면 요청하지 못한다 (409)")
    fun rejectsStaleVersion() {
        val projectId = studio.createProject("review-7")
        studio.makeReady(projectId)

        assertProblem(studio.post("/projects/$projectId/review-requests", """{"contentVersion":2}"""), 409, "STUDIO-013")
        assertProblem(studio.post("/projects/$projectId/review-requests", """{}"""), 400, "STUDIO-900")
    }

    @Test
    @DisplayName("동시에 여러 번 요청해도 심사 요청은 하나만 생긴다")
    fun createsOnlyOneUnderConcurrency() {
        val projectId = studio.createProject("review-race")
        studio.makeReady(projectId)
        val requests = 8
        val pool = Executors.newFixedThreadPool(requests)
        val start = CountDownLatch(1)
        val responses = try {
            val futures = (1..requests).map {
                pool.submit(Callable {
                    start.await()
                    studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
                })
            }
            start.countDown()
            futures.map { it.get() }
        } finally {
            pool.shutdownNow()
        }

        val statuses = responses.map { it.statusCode() }
        assertEquals(1, statuses.count { it == 201 }, statuses.toString())
        assertEquals(requests - 1, statuses.count { it == 200 }, statuses.toString())
        assertEquals(1, responses.map { field(it, "id") }.toSet().size)
        assertEquals(1, reviewRequestJpaRepository.findAll().count { it.projectId == projectId })
        // 발행도 한 번만 한다.
        assertEquals(1, FakeReview.received.size)
    }

    // 그 프로젝트의 outbox에서 다음 시도 시각이 지날 때까지 기다린다.
    private fun awaitDue(projectId: String) {
        val wait = outboxStore.findByKey(projectId).maxOf { it.nextAttemptAt }.toEpochMilli() - System.currentTimeMillis() + 50
        if (wait > 0) Thread.sleep(wait)
    }
}
