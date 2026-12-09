package com.esd.auth.api

import com.esd.auth.PostgresTestConfiguration
import com.esd.auth.domain.PasswordHasher
import com.esd.auth.storage.AccessTokenRepository
import com.esd.auth.storage.AccountRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.HexFormat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean

// 실제 포트에 서버를 띄우고 HTTP로 가입한 뒤 로그인한다. DB는 컨테이너의 PostgreSQL이다.
// 테스트끼리 DB를 같이 쓰므로 테스트마다 다른 이메일을 쓴다.
@Tag("db")
@ExtendWith(OutputCaptureExtension::class)
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LoginApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val accountRepository: AccountRepository,
    @param:Autowired private val accessTokenRepository: AccessTokenRepository,
) {
    // 진짜 PasswordHasher를 그대로 쓰면서 호출만 지켜본다.
    @MockitoSpyBean
    private lateinit var passwordHasher: PasswordHasher

    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("로그인하면 200과 토큰, 유효 시간(초)을 돌려준다")
    fun logsIn() {
        signup("login@example.com", "password-1234")

        val response = login("login@example.com", "password-1234")

        assertEquals(200, response.statusCode(), response.body())
        assertNotNull(tokenOf(response), response.body())
        assertTrue(response.body().contains("\"expiresIn\":3600"), response.body())
    }

    @Test
    @DisplayName("토큰은 해시로만 저장하고, 가입한 계정과 한 시간 뒤 만료 시각을 함께 둔다")
    fun storesTokenHashOnly() {
        signup("token-hash@example.com", "password-1234")
        val accountId = accountRepository.findAll().single { it.email == "token-hash@example.com" }.id
        val before = Instant.now()

        val token = tokenOf(login("token-hash@example.com", "password-1234"))!!

        val all = accessTokenRepository.findAll()
        assertTrue(all.none { it.tokenHash == token }, "토큰 원문이 저장됐다")
        val stored = all.single { it.tokenHash == sha256Hex(token) }
        assertEquals(accountId, stored.accountId)
        val lifetime = Duration.between(stored.createdAt, stored.expiresAt)
        assertEquals(Duration.ofHours(1), lifetime)
        assertFalse(stored.createdAt.isBefore(before.minusSeconds(5)))
    }

    @Test
    @DisplayName("로그인할 때마다 다른 토큰을 발급한다")
    fun issuesDifferentTokenEachTime() {
        signup("twice@example.com", "password-1234")

        val first = tokenOf(login("twice@example.com", "password-1234"))
        val second = tokenOf(login("twice@example.com", "password-1234"))

        assertNotNull(first)
        assertNotNull(second)
        assertNotEquals(first, second)
        // 256비트를 base64url로 적으면 43자다.
        assertEquals(43, first!!.length)
    }

    @Test
    @DisplayName("대소문자와 앞뒤 공백만 다른 이메일로도 로그인한다")
    fun logsInWithEmailVariant() {
        signup("variant@example.com", "password-1234")

        val response = login("  Variant@Example.COM ", "password-1234")

        assertEquals(200, response.statusCode(), response.body())
    }

    @Test
    @DisplayName("없는 이메일과 틀린 비밀번호는 상태, 헤더, 본문이 같은 401이다")
    fun failsTheSameWayForUnknownEmailAndWrongPassword() {
        signup("known@example.com", "password-1234")
        val tokensBefore = accessTokenRepository.count()

        val wrongPassword = login("known@example.com", "wrong-password")
        val unknownEmail = login("unknown@example.com", "password-1234")
        // 가입 규칙에 맞지 않는 입력도 같은 응답이다. 로그인에서 가입 규칙을 알려 주지 않는다.
        val malformedEmail = login("not-an-email", "password-1234")
        val shortPassword = login("known@example.com", "short")
        val emptyPassword = login("known@example.com", "")
        val tooLongPassword = login("known@example.com", "a".repeat(73))

        assertEquals(401, wrongPassword.statusCode(), wrongPassword.body())
        assertEquals("application/problem+json", wrongPassword.headers().firstValue("Content-Type").orElse(""))
        assertTrue(wrongPassword.body().contains("\"code\":\"AUTH-005\""), wrongPassword.body())
        listOf(unknownEmail, malformedEmail, shortPassword, emptyPassword, tooLongPassword).forEach { other ->
            assertEquals(wrongPassword.statusCode(), other.statusCode(), other.body())
            assertEquals(
                wrongPassword.headers().firstValue("Content-Type"),
                other.headers().firstValue("Content-Type"),
            )
            assertEquals(withoutTraceId(wrongPassword.body()), withoutTraceId(other.body()))
        }
        assertEquals(tokensBefore, accessTokenRepository.count())
    }

    @Test
    @DisplayName("없는 이메일이어도 비밀번호 검증을 한 번 돌린다")
    fun verifiesPasswordEvenForUnknownEmail() {
        clearInvocations(passwordHasher)

        login("nobody@example.com", "password-1234")

        // 해시 자리에 null이 들어간 호출이다. PasswordHasher가 이때 가짜 해시로 BCrypt를 돌리는 것은 PasswordHasherTest가 본다.
        verify(passwordHasher, times(1)).matches(anyString(), isNull())
    }

    @Test
    @DisplayName("필드가 빠졌거나 JSON이 깨진 요청은 400이다")
    fun rejectsUnreadableBody() {
        listOf("""{"email":"a@example.com"}""", """{"password":"password-1234"}""", """{"email":""", "").forEach { body ->
            val response = send("/login", body)

            assertEquals(400, response.statusCode(), "본문: $body")
            assertTrue(response.body().contains("\"code\":\"AUTH-900\""), response.body())
        }
    }

    @Test
    @DisplayName("응답과 로그에 비밀번호를 남기지 않고, 로그에 토큰을 남기지 않는다")
    fun doesNotLeakPasswordOrToken(output: CapturedOutput) {
        val rawPassword = "leak-check-password"
        signup("leak@example.com", rawPassword)

        val success = login("leak@example.com", rawPassword)
        val failure = login("leak@example.com", "$rawPassword-wrong")
        val broken = send("/login", """{"email":"leak@example.com","password":"$rawPassword"""")
        val token = tokenOf(success)!!

        assertFalse(success.body().contains(rawPassword))
        assertFalse(failure.body().contains(rawPassword))
        assertFalse(failure.body().contains("leak@example.com"))
        assertFalse(broken.body().contains(rawPassword))
        assertFalse(output.all.contains(rawPassword))
        assertFalse(output.all.contains(token))
        assertFalse(output.all.contains(sha256Hex(token)))
    }

    private fun signup(email: String, password: String) {
        val response = send("/accounts", """{"email":"$email","password":"$password"}""")
        assertEquals(201, response.statusCode(), response.body())
    }

    private fun login(email: String, password: String): HttpResponse<String> =
        send("/login", """{"email":"$email","password":"$password"}""")

    private fun send(path: String, body: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun tokenOf(response: HttpResponse<String>): String? =
        Regex(""""accessToken":"([A-Za-z0-9_-]+)"""").find(response.body())?.groupValues?.get(1)

    private fun withoutTraceId(body: String): String = body.replace(Regex(""""traceId":"[0-9a-f]+""""), "\"traceId\":\"-\"")

    private fun sha256Hex(value: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))
}
