package com.esd.catalog.api

import com.esd.catalog.PostgresTestConfiguration
import com.nimbusds.jose.JWSAlgorithm
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 실제 포트에 서버를 띄우고 내부 토큰의 확인과 경로 규칙을 본다. 내부 API는 상품 조회뿐이다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SecurityApiTest(
    @param:LocalServerPort private val port: Int,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("내부 토큰이 없거나 확인에 실패하면 401 CATALOG-001이다")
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
            val response = get("/internal/products", token)

            assertEquals(401, response.statusCode(), case)
            assertTrue(response.body().contains("\"code\":\"CATALOG-001\""), "$case: ${response.body()}")
        }
    }

    @Test
    @DisplayName("키를 교체하는 동안에는 한 서비스의 두 키를 모두 받는다")
    fun acceptsBothKeys() {
        val token = InternalTokens.sign(kid = InternalTokens.STUDIO_KID_2, key = InternalTokens.STUDIO_KEY_2)

        assertEquals(200, get("/internal/products", InternalTokens.sign()).statusCode())
        assertEquals(200, get("/internal/products", token).statusCode())
    }

    @Test
    @DisplayName("규칙에 없는 경로는 토큰이 없으면 401, 키가 등록된 서비스라도 403이다. 출시를 받던 POST /internal/releases도 없다")
    fun deniesPathsWithoutRule() {
        val anonymous = get("/internal/nope", token = null)
        val studio = get("/internal/nope", token = InternalTokens.sign())
        val release = client.send(
            HttpRequest.newBuilder(URI("http://localhost:$port/internal/releases"))
                .header("Content-Type", "application/json")
                .header("X-Internal-Token", InternalTokens.sign())
                .POST(HttpRequest.BodyPublishers.ofString(Releases.body(Releases.newId("rel"))))
                .build(),
            HttpResponse.BodyHandlers.ofString(),
        )

        assertEquals(401, anonymous.statusCode())
        assertEquals("application/problem+json", anonymous.headers().firstValue("Content-Type").orElse(""))
        assertTrue(anonymous.body().contains("\"traceId\":\""), anonymous.body())
        assertEquals(403, studio.statusCode())
        assertTrue(studio.body().contains("\"code\":\"CATALOG-002\""), studio.body())
        assertEquals(403, release.statusCode())
        assertTrue(release.body().contains("\"code\":\"CATALOG-002\""), release.body())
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
}
