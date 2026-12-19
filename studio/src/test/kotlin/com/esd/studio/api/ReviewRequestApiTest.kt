package com.esd.studio.api

import com.esd.outbox.OutboxRelay
import com.esd.outbox.OutboxStore
import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.buildBody
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.storePageBody
import com.esd.studio.storage.ReviewRequestJpaRepository
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.time.Duration
import java.time.Instant
import java.util.Base64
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

// 실제 포트에 서버를 띄우고 HTTP로 심사를 요청한다. review 자리에는 가짜 서버(FakeReview)를 세운다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeReviewConfiguration::class)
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
    @DisplayName("새 심사 요청은 review에 한 번 넘긴다. 본문은 요청 id, 요청 시각, 저장한 것과 같은 스냅샷이다")
    fun sendsNewRequestToReview() {
        val projectId = studio.createProject("review-send-1")
        studio.makeReady(projectId)

        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        val saved = reviewRequestJpaRepository.findById(id).orElseThrow()
        val sent = FakeReview.receivedFor(id)
        assertEquals(1, sent.size)
        assertEquals("POST", sent[0].method)
        assertEquals("/internal/review-requests", sent[0].path)
        assertEquals("application/json", sent[0].contentType)
        assertEquals(
            """{"reviewRequestId":"$id","requestedAt":"${saved.createdAt}","snapshot":${saved.snapshot}}""",
            sent[0].body,
        )
    }

    @Test
    @DisplayName("review에 싣는 내부 토큰은 studio가 자기 키로 서명한 것이고, 사용자를 싣지 않는다")
    fun signsServiceToken() {
        val projectId = studio.createProject("review-send-2")
        studio.makeReady(projectId)
        val before = Instant.now()

        val id = field(studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}"""), "id")

        val jwt = SignedJWT.parse(FakeReview.receivedFor(id).single().token)
        assertEquals(JWSAlgorithm.HS256, jwt.header.algorithm)
        assertEquals("studio-test-key", jwt.header.keyID)
        assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode("c3R1ZGlvLXRvLXJldmlldy10ZXN0LWtleS0zMmJ5dGU="))))
        val claims = jwt.jwtClaimsSet
        assertEquals("studio", claims.issuer)
        assertEquals(listOf("review"), claims.audience)
        assertNull(claims.subject)
        assertNull(claims.getClaim("account_type"))
        val lifetime = Duration.between(before, claims.expirationTime.toInstant())
        assertTrue(lifetime <= Duration.ofSeconds(61) && lifetime >= Duration.ofSeconds(55), lifetime.toString())
        // 사용자가 보낸 내부 토큰을 그대로 넘기지 않는다.
        assertTrue(jwt.serialize() != StudioClient.creatorToken())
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
        // 보낸 본문은 outbox에 저장한 payload 그대로다.
        assertEquals(row.payload, FakeReview.receivedFor(field(response, "id")).single().body)
    }

    @Test
    @DisplayName("review가 5xx로 답해도 심사 요청은 저장되고 201이다. relay가 다시 전달한다")
    fun relayDeliversAfterFailure() {
        val projectId = studio.createProject("review-outbox-2")
        studio.makeReady(projectId)
        FakeReview.status = 503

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
        FakeReview.status = 201
        outboxRelay.run()
        assertEquals(1, FakeReview.receivedFor(id).size)

        awaitDue(projectId)
        outboxRelay.run()

        val published = outboxStore.findByKey(projectId).single()
        assertEquals(2, published.attempts)
        assertNotNull(published.publishedAt)
        val sent = FakeReview.receivedFor(id)
        assertEquals(2, sent.size)
        assertEquals(sent[0].body, sent[1].body)
    }

    @Test
    @DisplayName("전달에 실패한 심사 요청을 다시 요청해도 바로 전달하지 않는다. 200이고 남은 것은 relay가 전달한다")
    fun requestingAgainLeavesDeliveryToRelay() {
        val projectId = studio.createProject("review-outbox-3")
        studio.makeReady(projectId)
        FakeReview.status = 500
        val first = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
        assertEquals(201, first.statusCode(), first.body())

        FakeReview.status = 201
        val again = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertEquals(200, again.statusCode(), again.body())
        assertEquals(first.body(), again.body())
        assertEquals(1, outboxStore.findByKey(projectId).single().attempts)
        assertEquals(1, FakeReview.receivedFor(field(first, "id")).size)

        awaitDue(projectId)
        outboxRelay.run()
        val row = outboxStore.findByKey(projectId).single()
        assertEquals(2, row.attempts)
        assertNotNull(row.publishedAt)
        assertEquals(2, FakeReview.receivedFor(field(first, "id")).size)
    }

    @Test
    @DisplayName("review가 4xx로 거절하면 응답은 201과 REQUESTED고 심사 요청은 FAILED가 된다. 그 요청은 다시 보내지 않고, 다시 요청하면 새 심사 요청이 생긴다")
    fun rejectedRequestIsNotRetried() {
        listOf(400, 401, 403, 409).forEachIndexed { index, status ->
            val projectId = studio.createProject("review-outbox-4-$index")
            studio.makeReady(projectId)
            FakeReview.status = status

            val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

            assertEquals(201, response.statusCode(), "review $status: ${response.body()}")
            val id = field(response, "id")
            // 응답은 전달 결과를 싣지 않는다.
            assertEquals("REQUESTED", field(response, "status"))
            assertEquals("FAILED", reviewRequestJpaRepository.findById(id).orElseThrow().status)
            val failed = outboxStore.findByKey(projectId).single()
            assertNotNull(failed.failedAt)
            assertEquals(status, failed.failedStatus)
            assertNull(failed.publishedAt)

            // relay는 거절된 것을 다시 전달하지 않는다.
            FakeReview.status = 201
            outboxRelay.run()
            assertEquals(1, FakeReview.receivedFor(id).size)
            assertTrue(studio.get("/projects/$projectId").body().contains("\"reviewRequest\":{\"id\":\"$id\",\"status\":\"FAILED\""))

            // 같은 내용으로 다시 요청하면 새 id의 심사 요청이 생기고 review에 전달된다. 거절된 요청은 FAILED로 남는다.
            val again = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")
            assertEquals(201, again.statusCode(), again.body())
            val newId = field(again, "id")
            assertTrue(id != newId)
            assertEquals("REQUESTED", field(again, "status"))
            assertEquals(1, FakeReview.receivedFor(newId).size)
            assertEquals(listOf("FAILED", "REQUESTED"), reviewRequestJpaRepository.findAll().filter { it.projectId == projectId }.map { it.status }.sorted())
        }
    }

    @Test
    @DisplayName("review가 이미 받은 요청이라고 답해도(200) 성공이다")
    fun acceptsAlreadyReceivedAnswer() {
        val projectId = studio.createProject("review-send-4")
        studio.makeReady(projectId)
        FakeReview.status = 200

        assertEquals(201, studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""").statusCode())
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
        // 이미 있는 요청은 review에 다시 넘기지 않는다.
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
        // 요청이 성립하지 않으면 review를 부르지 않는다.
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
        // review에도 한 번만 간다.
        assertEquals(1, FakeReview.received.size)
    }

    // 그 프로젝트의 outbox에서 다음 시도 시각이 지날 때까지 기다린다.
    private fun awaitDue(projectId: String) {
        val wait = outboxStore.findByKey(projectId).maxOf { it.nextAttemptAt }.toEpochMilli() - System.currentTimeMillis() + 50
        if (wait > 0) Thread.sleep(wait)
    }
}
