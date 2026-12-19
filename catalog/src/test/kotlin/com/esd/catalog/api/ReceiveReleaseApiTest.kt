package com.esd.catalog.api

import com.esd.catalog.PostgresTestConfiguration
import com.esd.catalog.storage.ProductJpaRepository
import com.esd.catalog.storage.ReleaseJpaRepository
import com.nimbusds.jose.JWSAlgorithm
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 실제 포트에 서버를 띄우고, studio 대신 테스트가 서명한 내부 토큰으로 출시를 요청한다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReceiveReleaseApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val releaseJpaRepository: ReleaseJpaRepository,
    @param:Autowired private val productJpaRepository: ProductJpaRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("처음 출시하면 상품을 만들고 201로 답한다")
    fun createsProduct() {
        val id = newId("rel")
        val code = newCode()
        val projectId = newId("prj")

        val response = post(body(id, code, projectId, title = "첫 게임"))

        assertEquals(201, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"id\":\"$id\""), response.body())
        assertTrue(response.body().contains("\"productCode\":\"$code\""), response.body())
        assertTrue(response.body().contains("\"contentVersion\":3"), response.body())
        assertTrue(response.body().contains("\"releasedAt\":\""), response.body())
        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(projectId, product.projectId)
        assertEquals(3, product.contentVersion)
        assertEquals("첫 게임", product.title)
        assertEquals(product.firstReleasedAt, product.releasedAt)
        // 스냅샷은 받은 내용 그대로 남는다.
        assertTrue(product.snapshot.contains("\"genres\":[\"ACTION\",\"PUZZLE\"]"), product.snapshot)
        assertTrue(product.snapshot.contains("\"videoUrl\":null"), product.snapshot)
        assertEquals(code, releaseJpaRepository.findById(id).orElseThrow().productCode)
    }

    @Test
    @DisplayName("같은 프로젝트의 더 높은 버전을 출시하면 상품 내용을 교체하고 첫 출시 시각은 유지한다")
    fun replacesWithNewerVersion() {
        val code = newCode()
        val projectId = newId("prj")
        post(body(newId("rel"), code, projectId, contentVersion = 3, title = "처음 제목"))
        val first = productJpaRepository.findById(code).orElseThrow()

        val response = post(body(newId("rel"), code, projectId, contentVersion = 5, title = "바뀐 제목"))

        assertEquals(201, response.statusCode(), response.body())
        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(5, product.contentVersion)
        assertEquals("바뀐 제목", product.title)
        assertEquals(first.firstReleasedAt, product.firstReleasedAt)
        assertFalse(product.releasedAt.isBefore(first.releasedAt))
    }

    @Test
    @DisplayName("늦게 도착한 낮은 버전의 출시는 이력만 남기고 상품은 그대로 둔다")
    fun keepsProductForOlderVersion() {
        val code = newCode()
        val projectId = newId("prj")
        post(body(newId("rel"), code, projectId, contentVersion = 5, title = "새 제목"))
        val olderId = newId("rel")

        val response = post(body(olderId, code, projectId, contentVersion = 3, title = "옛 제목"))

        assertEquals(201, response.statusCode(), response.body())
        assertTrue(releaseJpaRepository.existsById(olderId))
        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(5, product.contentVersion)
        assertEquals("새 제목", product.title)
    }

    @Test
    @DisplayName("같은 출시 요청을 다시 받으면 200으로 처음 결과를 답하고 상품을 건드리지 않는다")
    fun receivingAgainKeepsTheFirst() {
        val id = newId("rel")
        val code = newCode()
        val projectId = newId("prj")
        val first = post(body(id, code, projectId, title = "처음 제목"))

        val second = post(body(id, code, projectId, contentVersion = 9, title = "바뀐 제목"))

        assertEquals(201, first.statusCode(), first.body())
        assertEquals(200, second.statusCode(), second.body())
        assertEquals(first.body(), second.body())
        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(3, product.contentVersion)
        assertEquals("처음 제목", product.title)
    }

    @Test
    @DisplayName("같은 요청이 동시에 와도 출시와 상품은 하나다")
    fun concurrentDuplicatesCreateOne() {
        val id = newId("rel")
        val body = body(id, newCode(), newId("prj"))

        val statuses = ConcurrentLinkedQueue<Int>()
        val threads = (1..8).map { Thread.ofVirtual().start { statuses.add(post(body).statusCode()) } }
        threads.forEach { it.join() }

        assertEquals(1, statuses.count { it == 201 }, statuses.toString())
        assertEquals(7, statuses.count { it == 200 }, statuses.toString())
    }

    @Test
    @DisplayName("다른 프로젝트가 출시한 상품 코드면 409 CATALOG-004이고 출시 이력도 남기지 않는다")
    fun rejectsProductCodeOfAnotherProject() {
        val code = newCode()
        val ownerProject = newId("prj")
        post(body(newId("rel"), code, ownerProject, title = "주인의 게임"))
        val id = newId("rel")

        val response = post(body(id, code, newId("prj"), contentVersion = 9, title = "남의 게임"))

        assertEquals(409, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"code\":\"CATALOG-004\""), response.body())
        assertFalse(releaseJpaRepository.existsById(id))
        val product = productJpaRepository.findById(code).orElseThrow()
        assertEquals(ownerProject, product.projectId)
        assertEquals("주인의 게임", product.title)
    }

    @Test
    @DisplayName("내부 토큰이 없거나 확인에 실패하면 401 CATALOG-001이고 저장하지 않는다")
    fun rejectsUnauthenticated() {
        val tokens = mapOf(
            "토큰 없음" to null,
            "JWT가 아님" to "not-a-jwt",
            "모르는 키" to InternalTokens.sign(kid = "nope", key = InternalTokens.UNKNOWN_KEY),
            "서명이 다름" to InternalTokens.sign(key = InternalTokens.STUDIO_KEY_2),
            "HS384" to InternalTokens.sign(key = InternalTokens.UNKNOWN_KEY, algorithm = JWSAlgorithm.HS384),
            "review의 키로 studio라고 적음" to
                InternalTokens.sign(issuer = "studio", kid = InternalTokens.REVIEW_KID, key = InternalTokens.REVIEW_KEY),
            "다른 서비스에게 간 토큰" to InternalTokens.sign(audience = listOf("review")),
            "만료" to InternalTokens.sign(expiresAt = Instant.now().minusSeconds(30)),
            "만료 시각 없음" to InternalTokens.sign(expiresAt = null),
        )
        tokens.forEach { (case, token) ->
            val id = newId("rel")

            val response = post(body(id), token)

            assertEquals(401, response.statusCode(), case)
            assertTrue(response.body().contains("\"code\":\"CATALOG-001\""), "$case: ${response.body()}")
            assertFalse(releaseJpaRepository.existsById(id), case)
        }
    }

    @Test
    @DisplayName("키를 교체하는 동안에는 studio의 두 키를 모두 받는다")
    fun acceptsBothStudioKeys() {
        val token = InternalTokens.sign(kid = InternalTokens.STUDIO_KID_2, key = InternalTokens.STUDIO_KEY_2)

        assertEquals(201, post(body(newId("rel")), token).statusCode())
    }

    @Test
    @DisplayName("studio가 아닌 서비스가 호출하면 403 CATALOG-002다")
    fun rejectsOtherServices() {
        val id = newId("rel")
        val token = InternalTokens.sign(issuer = "review", kid = InternalTokens.REVIEW_KID, key = InternalTokens.REVIEW_KEY)

        val response = post(body(id), token)

        assertEquals(403, response.statusCode())
        assertTrue(response.body().contains("\"code\":\"CATALOG-002\""), response.body())
        assertFalse(releaseJpaRepository.existsById(id))
    }

    @Test
    @DisplayName("id의 모양이나 값이 틀리면 400 CATALOG-003이다")
    fun rejectsInvalidValues() {
        val bodies = mapOf(
            "출시 요청 id" to body("rel_1"),
            "다른 접두어의 id" to body(newId("rvw")),
            "프로젝트 id" to body(newId("rel"), projectId = "project-1"),
            "소유자 id" to body(newId("rel"), ownerId = "someone"),
            "버전" to body(newId("rel"), contentVersion = 0),
            "빈 상품 코드" to body(newId("rel"), productCode = ""),
            "빈 제목" to body(newId("rel"), title = ""),
        )
        bodies.forEach { (case, body) ->
            val response = post(body)

            assertEquals(400, response.statusCode(), case)
            assertTrue(response.body().contains("\"code\":\"CATALOG-003\""), "$case: ${response.body()}")
        }
    }

    @Test
    @DisplayName("본문이 깨졌거나 필드가 빠지면 400 CATALOG-900이고, 응답에 입력값을 싣지 않는다")
    fun rejectsBrokenBody() {
        val id = newId("rel")
        val bodies = listOf(
            "{",
            """{"releaseRequestId":"$id"}""",
            body(id).replace("\"buildChecksum\": \"${"a".repeat(64)}\"", "\"buildChecksum\": null"),
        )
        bodies.forEach { body ->
            val response = post(body)

            assertEquals(400, response.statusCode(), body)
            assertTrue(response.body().contains("\"code\":\"CATALOG-900\""), response.body())
            assertFalse(response.body().contains(id), response.body())
        }
        assertFalse(releaseJpaRepository.existsById(id))
    }

    @Test
    @DisplayName("규칙에 없는 경로는 토큰이 없으면 401, studio라도 403이다")
    fun deniesPathsWithoutRule() {
        val anonymous = get("/internal/nope", token = null)
        val studio = get("/internal/nope", token = InternalTokens.sign())

        assertEquals(401, anonymous.statusCode())
        assertEquals("application/problem+json", anonymous.headers().firstValue("Content-Type").orElse(""))
        assertTrue(anonymous.body().contains("\"traceId\":\""), anonymous.body())
        assertEquals(403, studio.statusCode())
        assertTrue(studio.body().contains("\"code\":\"CATALOG-002\""), studio.body())
    }

    @Test
    @DisplayName("health는 토큰 없이 답하지만, 틀린 토큰이 있으면 401이다")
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
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/internal/releases"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
        if (token != null) {
            builder.header("X-Internal-Token", token)
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun newId(prefix: String): String = prefix + "_" + UUID.randomUUID().toString().replace("-", "")

    // 테스트끼리 상품이 겹치지 않게 매번 새 상품 코드를 쓴다.
    private fun newCode(): String = "game." + UUID.randomUUID().toString().take(8)

    // studio가 보내는 본문과 같은 모양.
    private fun body(
        releaseRequestId: String,
        productCode: String = newCode(),
        projectId: String = newId("prj"),
        ownerId: String = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        contentVersion: Long = 3,
        title: String = "게임 제목",
    ): String = """
        {
          "releaseRequestId": "$releaseRequestId",
          "snapshot": {
            "projectId": "$projectId",
            "productCode": "$productCode",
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
