package com.esd.auth.api

import com.esd.auth.PostgresTestConfiguration
import com.esd.auth.domain.AccessTokenIssuer
import com.esd.auth.domain.AccountAppender
import com.esd.auth.domain.AccountType
import com.esd.auth.domain.NewAccount
import com.esd.auth.domain.PasswordHasher
import com.esd.auth.storage.AccessTokenEntity
import com.esd.auth.storage.AccessTokenJpaRepository
import com.esd.auth.storage.AccountJpaRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 실제 포트에 서버를 띄우고 HTTP로 로그인한 뒤, 받은 토큰을 검사 API에 묻는다.
@Tag("db")
@ExtendWith(OutputCaptureExtension::class)
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TokenIntrospectApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val accountJpaRepository: AccountJpaRepository,
    @param:Autowired private val accessTokenJpaRepository: AccessTokenJpaRepository,
    @param:Autowired private val accountAppender: AccountAppender,
    @param:Autowired private val passwordHasher: PasswordHasher,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("유효한 토큰이면 200과 active=true, 계정 id, 계정 타입, 만료 시각을 돌려준다")
    fun answersActive() {
        val before = Instant.now()
        val token = signupAndLogin("introspect", type = "CREATOR")
        val accountId = accountJpaRepository.findByLoginId("introspect")!!.id

        val response = introspect(token)

        assertEquals(200, response.statusCode(), response.body())
        assertTrue(response.body().contains("\"active\":true"), response.body())
        assertTrue(response.body().contains("\"accountId\":\"$accountId\""), response.body())
        assertTrue(response.body().contains("\"accountType\":\"CREATOR\""), response.body())
        val expiresAt = Regex(""""expiresAt":"([^"]+)"""").find(response.body())?.groupValues?.get(1)
        val remaining = Duration.between(before, Instant.parse(expiresAt!!))
        assertTrue(remaining > Duration.ofMinutes(59) && remaining <= Duration.ofMinutes(61), "남은 시간: $remaining")
    }

    @Test
    @DisplayName("심사자 계정은 가입으로 만들 수 없다. 이미 있는 심사자 계정이 로그인하면 계정 타입이 REVIEWER다")
    fun answersReviewerType() {
        val signup = send("/accounts", """{"loginId":"reviewer_01","type":"REVIEWER","email":"reviewer@example.com","password":"password-1234"}""")
        assertEquals(400, signup.statusCode(), signup.body())
        assertTrue(signup.body().contains("\"code\":\"AUTH-010\""), signup.body())

        // 가입을 거치지 않고 저장한다. DB의 타입 제약이 REVIEWER를 받는지도 여기서 확인된다.
        accountAppender.append(
            NewAccount("reviewer_01", AccountType.REVIEWER, "reviewer@example.com", passwordHasher.hash("password-1234")),
        )
        val login = send("/login", """{"loginId":"reviewer_01","password":"password-1234"}""")
        val token = Regex(""""accessToken":"([A-Za-z0-9_-]+)"""").find(login.body())!!.groupValues[1]

        val response = introspect(token)

        assertTrue(response.body().contains("\"active\":true"), response.body())
        assertTrue(response.body().contains("\"accountType\":\"REVIEWER\""), response.body())
    }

    @Test
    @DisplayName("없는 토큰, 빈 토큰, 터무니없이 긴 토큰, 저장된 해시 값은 모두 같은 200과 active=false다")
    fun answersInactiveForUnknownTokens() {
        val token = signupAndLogin("introspect_unknown")
        // DB에 있는 해시를 토큰인 것처럼 내도 통하지 않는다. DB가 새도 토큰을 쓸 수 없다는 뜻이다.
        val storedHash = AccessTokenIssuer.hash(token)

        listOf("no-such-token", "", "a".repeat(10_000), storedHash, "$token ").forEach { candidate ->
            val response = introspect(candidate)

            assertEquals(200, response.statusCode(), response.body())
            assertEquals("""{"active":false}""", response.body(), "토큰 길이: ${candidate.length}")
        }
    }

    @Test
    @DisplayName("만료된 토큰은 active=false이고, 없는 토큰과 응답이 같다")
    fun answersInactiveForExpiredToken() {
        signupAndLogin("introspect_expired")
        val accountId = accountJpaRepository.findByLoginId("introspect_expired")!!.id
        val expiredToken = "expired-token-for-test"
        val now = Instant.now()
        accessTokenJpaRepository.save(
            AccessTokenEntity(
                tokenHash = AccessTokenIssuer.hash(expiredToken),
                accountId = accountId,
                expiresAt = now.minusSeconds(1),
                createdAt = now.minusSeconds(3601),
            ),
        )

        val response = introspect(expiredToken)

        assertEquals(200, response.statusCode(), response.body())
        assertEquals("""{"active":false}""", response.body())
    }

    @Test
    @DisplayName("token 필드가 빠졌거나 JSON이 깨진 요청은 400이다")
    fun rejectsUnreadableBody() {
        listOf("{}", """{"token":null}""", """{"token":""", "").forEach { body ->
            val response = send("/tokens/introspect", body)

            assertEquals(400, response.statusCode(), "본문: $body")
            assertTrue(response.body().contains("\"code\":\"AUTH-900\""), response.body())
        }
    }

    @Test
    @DisplayName("로그에 토큰을 남기지 않는다")
    fun doesNotLogToken(output: CapturedOutput) {
        val token = signupAndLogin("introspect_log")

        introspect(token)
        introspect("unknown-token-for-log-check")
        send("/tokens/introspect", """{"token":"broken-token-for-log-check""")

        assertFalse(output.all.contains(token))
        assertFalse(output.all.contains("unknown-token-for-log-check"))
        assertFalse(output.all.contains("broken-token-for-log-check"))
    }

    private fun introspect(token: String): HttpResponse<String> = send("/tokens/introspect", """{"token":"$token"}""")

    private fun signupAndLogin(loginId: String, type: String = "MEMBER"): String {
        val signup = """{"loginId":"$loginId","type":"$type","email":"$loginId@example.com","password":"password-1234"}"""
        assertEquals(201, send("/accounts", signup).statusCode())
        val login = send("/login", """{"loginId":"$loginId","password":"password-1234"}""")
        return Regex(""""accessToken":"([A-Za-z0-9_-]+)"""").find(login.body())!!.groupValues[1]
    }

    private fun send(path: String, body: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }
}
