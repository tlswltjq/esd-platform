package com.esd.auth.api

import com.esd.auth.PostgresTestConfiguration
import com.esd.auth.storage.AccountRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder

// 실제 포트에 서버를 띄우고 HTTP로 가입을 요청한다. DB는 컨테이너의 PostgreSQL이다.
// 테스트끼리 DB를 같이 쓰므로 테스트마다 다른 이메일을 쓴다.
@Tag("db")
@ExtendWith(OutputCaptureExtension::class)
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SignupApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val accountRepository: AccountRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("가입하면 201과 계정 id를 돌려준다")
    fun signsUp() {
        val response = signup("""{"email":"new@example.com","password":"password-1234"}""")

        assertEquals(201, response.statusCode())
        assertTrue(Regex("""\{"id":"usr_[0-9a-f]{32}"}""").matches(response.body()), response.body())
    }

    @Test
    @DisplayName("비밀번호는 해시로 저장하고, 응답에는 비밀번호도 해시도 싣지 않는다")
    fun storesHashOnly() {
        val rawPassword = "plain-password-1234"

        val response = signup("""{"email":"hash@example.com","password":"$rawPassword"}""")

        val stored = accountRepository.findAll().single { it.email == "hash@example.com" }
        assertEquals(201, response.statusCode())
        assertFalse(stored.passwordHash.contains(rawPassword))
        assertTrue(BCryptPasswordEncoder().matches(rawPassword, stored.passwordHash))
        assertFalse(response.body().contains(rawPassword))
        assertFalse(response.body().contains(stored.passwordHash))
    }

    @Test
    @DisplayName("이메일은 정규화해서 저장한다")
    fun storesNormalizedEmail() {
        val response = signup("""{"email":"  Mixed.Case@Example.COM ","password":"password-1234"}""")

        assertEquals(201, response.statusCode())
        assertEquals(1, accountRepository.findAll().count { it.email == "mixed.case@example.com" })
    }

    @Test
    @DisplayName("이미 가입된 이메일은 409로 거절한다. 대소문자와 공백만 다른 이메일도 같다")
    fun rejectsDuplicateEmail() {
        assertEquals(201, signup("""{"email":"dup@example.com","password":"password-1234"}""").statusCode())

        val same = signup("""{"email":"dup@example.com","password":"another-password"}""")
        val variant = signup("""{"email":" DUP@Example.com ","password":"another-password"}""")

        assertEquals(409, same.statusCode())
        assertTrue(same.body().contains("\"code\":\"AUTH-004\""), same.body())
        assertEquals(409, variant.statusCode())
        assertEquals(1, accountRepository.findAll().count { it.email == "dup@example.com" })
    }

    @Test
    @DisplayName("규칙에 맞지 않는 입력은 400과 어긴 규칙의 코드로 거절하고 저장하지 않는다")
    fun rejectsInvalidInput() {
        val before = accountRepository.count()
        val cases = listOf(
            """{"email":"not-an-email","password":"password-1234"}""" to "AUTH-001",
            """{"email":"short@example.com","password":"12345678901"}""" to "AUTH-002",
            """{"email":"long@example.com","password":"${"a".repeat(73)}"}""" to "AUTH-003",
            // 아래는 Spring이 컨트롤러에 닿기 전에 거절한다.
            """{"email":"missing-password@example.com"}""" to "AUTH-900",
            """{"password":"password-1234"}""" to "AUTH-900",
            """{"email":null,"password":"password-1234"}""" to "AUTH-900",
            """{"email":"broken@example.com","password":""" to "AUTH-900",
            "" to "AUTH-900",
        )

        cases.forEach { (body, code) ->
            val response = signup(body)

            assertEquals(400, response.statusCode(), "본문: $body")
            assertTrue(response.body().contains("\"code\":\"$code\""), "본문: $body, 응답: ${response.body()}")
        }
        assertEquals(before, accountRepository.count())
    }

    @Test
    @DisplayName("오류 응답은 모두 같은 모양이고, 보낸 이메일과 비밀번호를 싣지 않는다")
    fun errorsShareOneShapeWithoutInput() {
        val email = "shape-check@example.com"
        val rawPassword = "shape-check-password"
        signup("""{"email":"$email","password":"$rawPassword"}""")

        val responses = listOf(
            409 to signup("""{"email":"$email","password":"$rawPassword"}"""),
            400 to signup("""{"email":"$email","password":"short"}"""),
            // Spring 내장 오류: 깨진 JSON, 지원하지 않는 미디어 타입, 지원하지 않는 메서드, 없는 경로
            400 to signup("""{"email":"$email","password":"$rawPassword""""),
            415 to send("POST", "/accounts", """{"email":"$email","password":"$rawPassword"}""", "text/plain"),
            405 to send("DELETE", "/accounts?email=$email", null, null),
            404 to send("GET", "/no-such-path/$email", null, null),
        )

        responses.forEach { (status, response) ->
            val body = response.body()
            assertEquals(status, response.statusCode(), body)
            assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""), body)
            assertTrue(body.contains("\"type\":\"about:blank\""), body)
            assertTrue(body.contains("\"status\":$status"), body)
            assertTrue(Regex(""""title":"[^"]+"""").containsMatchIn(body), body)
            assertTrue(Regex(""""detail":"[^"]+"""").containsMatchIn(body), body)
            assertTrue(Regex(""""code":"AUTH-\d{3}"""").containsMatchIn(body), body)
            assertTrue(Regex(""""traceId":"[0-9a-f]{16,32}"""").containsMatchIn(body), body)
            assertFalse(body.contains("instance"), body)
            assertFalse(body.contains(email), body)
            assertFalse(body.contains(rawPassword), body)
        }
    }

    @Test
    @DisplayName("가입이 성공하든 실패하든 로그에 비밀번호를 남기지 않는다")
    fun doesNotLogPassword(output: CapturedOutput) {
        val rawPassword = "log-check-password"

        signup("""{"email":"log-check@example.com","password":"$rawPassword"}""")
        signup("""{"email":"log-check@example.com","password":"$rawPassword"}""")
        signup("""{"email":"bad-email","password":"$rawPassword"}""")
        signup("""{"email":"log-check-2@example.com","password":"$rawPassword"""")
        send("POST", "/accounts", """{"email":"log-check-3@example.com","password":"$rawPassword"}""", "text/plain")

        assertFalse(output.all.contains(rawPassword))
    }

    @Test
    @DisplayName("같은 이메일로 동시에 가입하면 하나만 201이고 나머지는 409다")
    fun allowsOnlyOneOfConcurrentSignups() {
        val requests = 8
        val pool = Executors.newFixedThreadPool(requests)
        val start = CountDownLatch(1)
        try {
            val futures = (1..requests).map {
                pool.submit(Callable {
                    start.await()
                    signup("""{"email":"race@example.com","password":"password-1234"}""").statusCode()
                })
            }
            start.countDown()
            val statuses = futures.map { it.get() }

            assertEquals(1, statuses.count { it == 201 }, "응답: $statuses")
            assertEquals(requests - 1, statuses.count { it == 409 }, "응답: $statuses")
            assertEquals(1, accountRepository.findAll().count { it.email == "race@example.com" })
        } finally {
            pool.shutdownNow()
        }
    }

    private fun signup(body: String): HttpResponse<String> = send("POST", "/accounts", body, "application/json")

    private fun send(method: String, path: String, body: String?, contentType: String?): HttpResponse<String> {
        val publisher = if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body)
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path")).method(method, publisher)
        if (contentType != null) {
            builder.header("Content-Type", contentType)
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }
}
