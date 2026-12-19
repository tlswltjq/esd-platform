package com.esd.auth.api

import com.esd.auth.PostgresTestConfiguration
import com.esd.auth.storage.AccountJpaRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant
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

// 실제 포트에 서버를 띄우고, 게이트웨이 대신 테스트가 서명한 내부 토큰으로 GET /accounts/me를 부른다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AccountMeApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val accountJpaRepository: AccountJpaRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("내부 토큰이 가리키는 계정의 id, 로그인 아이디, 타입, 이메일을 돌려준다. 비밀번호 해시는 싣지 않는다")
    fun returnsOwnAccount() {
        val account = signup("me_user", type = "CREATOR")

        val response = me(mapOf("X-Internal-Token" to InternalTokens.sign(subject = account.id)))

        assertEquals(200, response.statusCode(), response.body())
        assertEquals("""{"id":"${account.id}","loginId":"me_user","type":"CREATOR","email":"me_user@example.com"}""", response.body())
        assertFalse(response.body().contains(account.passwordHash))
    }

    @Test
    @DisplayName("내부 토큰이 없으면 401이다. 계정 id를 평문 헤더로 적어 보내도, 액세스 토큰을 직접 보내도 통하지 않는다")
    fun rejectsRequestWithoutInternalToken() {
        val account = signup("me_forged")
        val loginBody = """{"loginId":"me_forged","password":"password-1234"}"""
        val accessToken = Regex(""""accessToken":"([A-Za-z0-9_-]+)"""")
            .find(post("/login", loginBody).body())!!.groupValues[1]

        val responses = listOf(
            me(emptyMap()),
            me(mapOf("X-Account-Id" to account.id.toString())),
            me(mapOf("Authorization" to "Bearer $accessToken")),
            me(mapOf("X-Internal-Token" to account.id.toString())),
        )

        responses.forEach { response ->
            assertUnauthenticated(response)
            assertFalse(response.body().contains("me_forged"), response.body())
        }
    }

    @Test
    @DisplayName("확인에 실패한 내부 토큰은 이유와 상관없이 같은 401이다")
    fun rejectsInvalidInternalTokenTheSameWay() {
        val account = signup("me_invalid")
        val subject = account.id

        val responses = listOf(
            InternalTokens.sign(subject = subject, key = InternalTokens.UNKNOWN_KEY),
            InternalTokens.sign(subject = subject, expiresAt = Instant.now().minusSeconds(30)),
            InternalTokens.sign(subject = subject, audience = listOf("order")),
            InternalTokens.sign(subject = subject, issuer = "someone-else"),
            InternalTokens.sign(subject = subject, kid = "no-such-key"),
        ).map { token -> me(mapOf("X-Internal-Token" to token)) }

        responses.forEach { response ->
            assertUnauthenticated(response)
            assertEquals(withoutTraceId(responses.first().body()), withoutTraceId(response.body()))
        }
    }

    @Test
    @DisplayName("내부 토큰은 유효하지만 그 계정이 없으면 404다")
    fun answersNotFoundForMissingAccount() {
        val response = me(mapOf("X-Internal-Token" to InternalTokens.sign(subject = "usr_00000000000000000000000000000000")))

        assertEquals(404, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"code\":\"AUTH-007\""), response.body())
    }

    @Test
    @DisplayName("규칙에 적지 않은 경로는 아무도 쓰지 못한다. 토큰이 없으면 401, 확인된 계정이라도 403 AUTH-011이다")
    fun deniesPathsWithoutRule() {
        val account = signup("me_norule")
        val token = InternalTokens.sign(subject = account.id)

        assertUnauthenticated(get("/accounts", emptyMap()))
        val forbidden = get("/accounts", mapOf("X-Internal-Token" to token))
        assertEquals(403, forbidden.statusCode(), forbidden.body())
        assertEquals("application/problem+json", forbidden.headers().firstValue("Content-Type").orElse(""))
        assertTrue(forbidden.body().contains("\"code\":\"AUTH-011\""), forbidden.body())
    }

    @Test
    @DisplayName("Security가 거절한 응답은 세션 쿠키나 로그인 안내를 싣지 않는다")
    fun securityRejectionsAreStateless() {
        val response = me(emptyMap())

        assertUnauthenticated(response)
        assertTrue(response.body().contains("\"traceId\":\""), response.body())
        assertTrue(response.headers().firstValue("Set-Cookie").isEmpty)
        assertTrue(response.headers().firstValue("WWW-Authenticate").isEmpty)
    }

    @Test
    @DisplayName("가입과 로그인은 내부 토큰 없이 받지만, 틀린 내부 토큰을 들고 오면 401이다")
    fun openPathsRejectBadInternalToken() {
        val body = """{"loginId":"me_open","type":"MEMBER","email":"me_open@example.com","password":"password-1234"}"""
        val request = HttpRequest.newBuilder(URI("http://localhost:$port/accounts"))
            .header("Content-Type", "application/json")
            .header("X-Internal-Token", "not-a-jwt")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()

        assertUnauthenticated(client.send(request, HttpResponse.BodyHandlers.ofString()))
        assertEquals(201, post("/accounts", body).statusCode())
    }

    private fun get(path: String, headers: Map<String, String>): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path")).GET()
        headers.forEach { (name, value) -> builder.header(name, value) }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun assertUnauthenticated(response: HttpResponse<String>) {
        assertEquals(401, response.statusCode(), response.body())
        assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""))
        assertTrue(response.body().contains("\"code\":\"AUTH-006\""), response.body())
    }

    private fun signup(loginId: String, type: String = "MEMBER") = run {
        val body = """{"loginId":"$loginId","type":"$type","email":"$loginId@example.com","password":"password-1234"}"""
        assertEquals(201, post("/accounts", body).statusCode())
        accountJpaRepository.findByLoginId(loginId)!!
    }

    private fun me(headers: Map<String, String>): HttpResponse<String> {
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port/accounts/me")).GET()
        headers.forEach { (name, value) -> builder.header(name, value) }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun post(path: String, body: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun withoutTraceId(body: String): String = body.replace(Regex(""""traceId":"[0-9a-f]+""""), "\"traceId\":\"-\"")
}
