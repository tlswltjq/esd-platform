package com.esd.auth.api

import com.esd.auth.PostgresTestConfiguration
import com.esd.auth.storage.AccountJpaRepository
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
    @param:Autowired private val accountJpaRepository: AccountJpaRepository,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("가입하면 201과 계정 id를 돌려준다")
    fun signsUp() {
        val response = signup(body(loginId = "new_user", email = "new@example.com"))

        assertEquals(201, response.statusCode())
        assertTrue(Regex("""\{"id":"usr_[0-9a-f]{32}"}""").matches(response.body()), response.body())
    }

    @Test
    @DisplayName("로그인 아이디, 타입, 이메일을 저장한다. 아이디와 이메일은 정규화한다")
    fun storesNormalizedInput() {
        val response = signup(body(loginId = "  Mixed_Case1 ", type = "CREATOR", email = "  Mixed.Case@Example.COM "))

        assertEquals(201, response.statusCode(), response.body())
        val stored = accountJpaRepository.findByLoginId("mixed_case1")!!
        assertEquals("CREATOR", stored.type)
        assertEquals("mixed.case@example.com", stored.email)
    }

    @Test
    @DisplayName("비밀번호는 해시로 저장하고, 응답에는 비밀번호도 해시도 싣지 않는다")
    fun storesHashOnly() {
        val rawPassword = "plain-password-1234"

        val response = signup(body(loginId = "hash_user", email = "hash@example.com", password = rawPassword))

        val stored = accountJpaRepository.findByLoginId("hash_user")!!
        assertEquals(201, response.statusCode())
        assertFalse(stored.passwordHash.contains(rawPassword))
        assertTrue(BCryptPasswordEncoder().matches(rawPassword, stored.passwordHash))
        assertFalse(response.body().contains(rawPassword))
        assertFalse(response.body().contains(stored.passwordHash))
    }

    @Test
    @DisplayName("이미 쓰이는 로그인 아이디는 409로 거절한다. 타입과 이메일이 달라도, 대소문자와 공백만 달라도 같다")
    fun rejectsDuplicateLoginId() {
        assertEquals(201, signup(body(loginId = "dup_login", email = "dup-login-1@example.com")).statusCode())

        val same = signup(body(loginId = "dup_login", type = "CREATOR", email = "dup-login-2@example.com"))
        val variant = signup(body(loginId = " DUP_Login ", email = "dup-login-3@example.com"))

        assertEquals(409, same.statusCode())
        assertTrue(same.body().contains("\"code\":\"AUTH-009\""), same.body())
        assertEquals(409, variant.statusCode())
        assertTrue(variant.body().contains("\"code\":\"AUTH-009\""), variant.body())
        assertEquals(1, accountJpaRepository.findAll().count { it.loginId == "dup_login" })
    }

    @Test
    @DisplayName("같은 타입으로 이미 가입된 이메일은 409로 거절한다. 대소문자와 공백만 다른 이메일도 같다")
    fun rejectsDuplicateEmailWithinType() {
        assertEquals(201, signup(body(loginId = "dup_email_1", email = "dup@example.com")).statusCode())

        val same = signup(body(loginId = "dup_email_2", email = "dup@example.com"))
        val variant = signup(body(loginId = "dup_email_3", email = " DUP@Example.com "))

        assertEquals(409, same.statusCode())
        assertTrue(same.body().contains("\"code\":\"AUTH-004\""), same.body())
        assertEquals(409, variant.statusCode())
        assertEquals(1, accountJpaRepository.findAll().count { it.email == "dup@example.com" })
    }

    @Test
    @DisplayName("같은 이메일이라도 타입이 다르면 계정을 따로 만들 수 있다")
    fun allowsSameEmailAcrossTypes() {
        val member = signup(body(loginId = "both_member", type = "MEMBER", email = "both@example.com"))
        val creator = signup(body(loginId = "both_creator", type = "CREATOR", email = "both@example.com"))

        assertEquals(201, member.statusCode(), member.body())
        assertEquals(201, creator.statusCode(), creator.body())
        assertEquals(
            setOf("MEMBER", "CREATOR"),
            accountJpaRepository.findAll().filter { it.email == "both@example.com" }.map { it.type }.toSet(),
        )
    }

    @Test
    @DisplayName("규칙에 맞지 않는 입력은 400과 어긴 규칙의 코드로 거절하고 저장하지 않는다")
    fun rejectsInvalidInput() {
        val before = accountJpaRepository.count()
        val cases = listOf(
            body(loginId = "bad_email", email = "not-an-email") to "AUTH-001",
            body(loginId = "short_pw", email = "short@example.com", password = "12345678901") to "AUTH-002",
            body(loginId = "long_pw", email = "long@example.com", password = "a".repeat(73)) to "AUTH-003",
            body(loginId = "abc", email = "short-id@example.com") to "AUTH-008",
            body(loginId = "a".repeat(21), email = "long-id@example.com") to "AUTH-008",
            body(loginId = "has-dash", email = "dash-id@example.com") to "AUTH-008",
            body(loginId = "has space", email = "space-id@example.com") to "AUTH-008",
            body(loginId = "한글아이디", email = "korean-id@example.com") to "AUTH-008",
            body(loginId = "bad_type_1", type = "ADMIN", email = "admin-type@example.com") to "AUTH-010",
            body(loginId = "bad_type_2", type = "REVIEWER", email = "reviewer-type@example.com") to "AUTH-010",
            body(loginId = "bad_type_3", type = "member", email = "lower-type@example.com") to "AUTH-010",
            body(loginId = "bad_type_4", type = "", email = "empty-type@example.com") to "AUTH-010",
            // 아래는 Spring이 컨트롤러에 닿기 전에 거절한다.
            """{"loginId":"missing_pw","type":"MEMBER","email":"missing-password@example.com"}""" to "AUTH-900",
            """{"type":"MEMBER","email":"missing-id@example.com","password":"password-1234"}""" to "AUTH-900",
            """{"loginId":"missing_type","email":"missing-type@example.com","password":"password-1234"}""" to "AUTH-900",
            """{"loginId":"null_email","type":"MEMBER","email":null,"password":"password-1234"}""" to "AUTH-900",
            """{"loginId":"broken","type":"MEMBER","email":"broken@example.com","password":""" to "AUTH-900",
            "" to "AUTH-900",
        )

        cases.forEach { (body, code) ->
            val response = signup(body)

            assertEquals(400, response.statusCode(), "본문: $body")
            assertTrue(response.body().contains("\"code\":\"$code\""), "본문: $body, 응답: ${response.body()}")
        }
        assertEquals(before, accountJpaRepository.count())
    }

    @Test
    @DisplayName("오류 응답은 모두 같은 모양이고, 보낸 아이디와 이메일과 비밀번호를 싣지 않는다")
    fun errorsShareOneShapeWithoutInput() {
        val loginId = "shape_check_login"
        val email = "shape-check@example.com"
        val rawPassword = "shape-check-password"
        val valid = body(loginId = loginId, email = email, password = rawPassword)
        signup(valid)

        val responses = listOf(
            409 to signup(valid),
            409 to signup(body(loginId = "${loginId}_2", email = email, password = rawPassword)),
            400 to signup(body(loginId = loginId, email = email, password = "short")),
            400 to signup(body(loginId = "$loginId-too-long-and-dashed", email = email, password = rawPassword)),
            // Spring 내장 오류: 깨진 JSON, 지원하지 않는 미디어 타입
            400 to signup(valid.dropLast(1)),
            415 to send("POST", "/accounts", valid, "text/plain"),
            // Security가 거절한 요청: 규칙에 적지 않은 메서드와 경로. 로그인하지 않았으므로 401이다.
            401 to send("DELETE", "/accounts?email=$email&loginId=$loginId", null, null),
            401 to send("GET", "/no-such-path/$email/$loginId", null, null),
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
            assertFalse(body.contains(loginId), body)
            assertFalse(body.contains(email), body)
            assertFalse(body.contains(rawPassword), body)
        }
    }

    @Test
    @DisplayName("가입이 성공하든 실패하든 로그에 비밀번호를 남기지 않는다")
    fun doesNotLogPassword(output: CapturedOutput) {
        val rawPassword = "log-check-password"
        val valid = body(loginId = "log_check", email = "log-check@example.com", password = rawPassword)

        signup(valid)
        signup(valid)
        signup(body(loginId = "log_check_2", email = "bad-email", password = rawPassword))
        signup(body(loginId = "log_check_3", email = "log-check-3@example.com", password = rawPassword).dropLast(1))
        send("POST", "/accounts", body(loginId = "log_check_4", email = "log-check-4@example.com", password = rawPassword), "text/plain")

        assertFalse(output.all.contains(rawPassword))
    }

    @Test
    @DisplayName("같은 로그인 아이디로 동시에 가입하면 하나만 201이고 나머지는 409다")
    fun allowsOnlyOneOfConcurrentSignupsWithSameLoginId() {
        val statuses = signupConcurrently { n -> body(loginId = "race_login", email = "race-login-$n@example.com") }

        assertEquals(1, statuses.count { it == 201 }, "응답: $statuses")
        assertEquals(statuses.size - 1, statuses.count { it == 409 }, "응답: $statuses")
        assertEquals(1, accountJpaRepository.findAll().count { it.loginId == "race_login" })
    }

    @Test
    @DisplayName("같은 타입과 이메일로 동시에 가입하면 아이디가 달라도 하나만 201이고 나머지는 409다")
    fun allowsOnlyOneOfConcurrentSignupsWithSameEmail() {
        val statuses = signupConcurrently { n -> body(loginId = "race_email_$n", email = "race@example.com") }

        assertEquals(1, statuses.count { it == 201 }, "응답: $statuses")
        assertEquals(statuses.size - 1, statuses.count { it == 409 }, "응답: $statuses")
        assertEquals(1, accountJpaRepository.findAll().count { it.email == "race@example.com" })
    }

    // 요청 여덟 개를 한꺼번에 보내고 상태 코드를 모은다. 본문은 요청 번호로 만든다.
    private fun signupConcurrently(bodyOf: (Int) -> String): List<Int> {
        val requests = 8
        val pool = Executors.newFixedThreadPool(requests)
        val start = CountDownLatch(1)
        try {
            val futures = (1..requests).map { n ->
                pool.submit(Callable {
                    start.await()
                    signup(bodyOf(n)).statusCode()
                })
            }
            start.countDown()
            return futures.map { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun body(
        loginId: String,
        email: String,
        type: String = "MEMBER",
        password: String = "password-1234",
    ): String = """{"loginId":"$loginId","type":"$type","email":"$email","password":"$password"}"""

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
