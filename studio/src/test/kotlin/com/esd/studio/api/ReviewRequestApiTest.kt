package com.esd.studio.api

import com.esd.studio.PostgresTestConfiguration
import com.esd.studio.api.StudioClient.Companion.assertProblem
import com.esd.studio.api.StudioClient.Companion.buildBody
import com.esd.studio.api.StudioClient.Companion.field
import com.esd.studio.api.StudioClient.Companion.storePageBody
import com.esd.studio.storage.ReviewRequestRepository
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
    @param:Autowired private val reviewRequestRepository: ReviewRequestRepository,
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

        val saved = reviewRequestRepository.findById(id).orElseThrow()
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
        val saved = reviewRequestRepository.findById(id).orElseThrow()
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
    @DisplayName("review가 받지 않으면 502이고 심사 요청은 저장되지 않는다. review가 돌아오면 같은 요청이 성공한다")
    fun failsWhenReviewRejects() {
        val projectId = studio.createProject("review-send-3")
        studio.makeReady(projectId)

        listOf(500, 503, 401, 403, 400).forEach { status ->
            FakeReview.status = status
            val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

            assertProblem(response, 502, "STUDIO-019")
            assertEquals(0, reviewRequestRepository.findAll().count { it.projectId == projectId }, "review의 답: $status")
        }
        assertTrue(studio.get("/projects/$projectId").body().contains(""""reviewRequest":null"""))

        FakeReview.status = 201
        val retried = studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}""")

        assertEquals(201, retried.statusCode(), retried.body())
        assertEquals(1, reviewRequestRepository.findAll().count { it.projectId == projectId })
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
        assertEquals(1, reviewRequestRepository.findAll().count { it.projectId == projectId })
    }

    @Test
    @DisplayName("요청 뒤에 내용을 고쳐도 스냅샷은 그대로이고, 이전 내용의 심사가 진행 중이면 새로 요청하지 못한다 (409)")
    fun keepsSnapshotAndBlocksNewRequestWhileInProgress() {
        val projectId = studio.createProject("review-3")
        studio.makeReady(projectId)
        val id = field(studio.post("/projects/$projectId/review-requests", """{"contentVersion":3}"""), "id")
        val before = reviewRequestRepository.findById(id).orElseThrow().snapshot

        assertEquals(200, studio.put("/projects/$projectId/store-page", storePageBody(contentVersion = 3, title = "고친 제목")).statusCode())
        val response = studio.post("/projects/$projectId/review-requests", """{"contentVersion":4}""")

        assertProblem(response, 409, "STUDIO-017")
        assertEquals(before, reviewRequestRepository.findById(id).orElseThrow().snapshot)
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

        assertEquals(0, reviewRequestRepository.findAll().count { it.projectId in setOf(empty, noBuild, noGenre) })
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
        assertEquals(1, reviewRequestRepository.findAll().count { it.projectId == projectId })
        // review에도 한 번만 간다.
        assertEquals(1, FakeReview.received.size)
    }
}
