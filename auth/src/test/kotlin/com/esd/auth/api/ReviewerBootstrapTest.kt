package com.esd.auth.api

import com.esd.auth.PostgresTestConfiguration
import com.esd.auth.application.EnsureReviewerAccount
import com.esd.auth.domain.AccountId
import com.esd.auth.domain.AccountType
import com.esd.auth.domain.NewAccount
import com.esd.auth.domain.DuplicateEmailException
import com.esd.auth.domain.InvalidSignupInputException
import com.esd.auth.domain.LoginIdTakenByOtherTypeException
import com.esd.auth.storage.AccountJpaRepository
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

private const val PASSWORD = "boot-reviewer-password"

// 심사자 계정 설정을 준 채로 서버를 띄운다. 기동이 끝났을 때 계정이 있어야 한다.
@Tag("db")
@ExtendWith(OutputCaptureExtension::class)
@Import(PostgresTestConfiguration::class)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "bootstrap.reviewer.login-id=boot_reviewer",
        "bootstrap.reviewer.email=Boot.Reviewer@Example.com",
        "bootstrap.reviewer.password=$PASSWORD",
    ],
)
class ReviewerBootstrapTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val accountJpaRepository: AccountJpaRepository,
    @param:Autowired private val runner: ReviewerBootstrapRunner,
    @param:Autowired private val ensureReviewerAccount: EnsureReviewerAccount,
    @param:Autowired private val accountRepository: com.esd.auth.storage.AccountRepository,
    @param:Autowired private val transactionTemplate: org.springframework.transaction.support.TransactionTemplate,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("기동하면 설정에 적힌 심사자 계정이 있고, 그 아이디와 비밀번호로 로그인된다")
    fun createsReviewerOnStartup(output: CapturedOutput) {
        val account = accountJpaRepository.findByLoginId("boot_reviewer")!!

        assertEquals("REVIEWER", account.type)
        assertEquals(200, login("boot_reviewer", PASSWORD).statusCode())
        assertFalse(output.all.contains(PASSWORD))
    }

    @Test
    @DisplayName("다시 기동해도 계정은 하나이고 그대로다")
    fun runningAgainChangesNothing() {
        val before = accountJpaRepository.findByLoginId("boot_reviewer")!!

        runner.run(DefaultApplicationArguments())

        val after = accountJpaRepository.findByLoginId("boot_reviewer")!!
        assertEquals(before.id, after.id)
        assertEquals(before.passwordHash, after.passwordHash)
        assertEquals(1, accountJpaRepository.findAll().count { it.type == "REVIEWER" && it.loginId == "boot_reviewer" })
    }

    @Test
    @DisplayName("이미 있는 아이디면 다른 비밀번호를 주어도 비밀번호를 바꾸지 않는다")
    fun keepsPasswordOfExistingAccount() {
        val created = ensureReviewerAccount.execute("boot_reviewer", "other@example.com", "another-password-1")

        assertFalse(created)
        assertEquals(200, login("boot_reviewer", PASSWORD).statusCode())
        assertEquals(401, login("boot_reviewer", "another-password-1").statusCode())
    }

    @Test
    @DisplayName("없는 아이디면 새 심사자 계정을 만든다")
    fun createsWhenAbsent() {
        val created = ensureReviewerAccount.execute("second_reviewer", "second@example.com", "second-password-1")

        assertTrue(created)
        assertEquals("REVIEWER", accountJpaRepository.findByLoginId("second_reviewer")!!.type)
    }

    @Test
    @DisplayName("같은 심사자 계정을 동시에 만들어도 하나만 생기고 모두 예외 없이 끝난다")
    fun concurrentBootstrapCreatesOne() {
        val start = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        val results = try {
            (1..8).map {
                pool.submit(java.util.concurrent.Callable {
                    start.await()
                    ensureReviewerAccount.execute("racing_reviewer", "racing@example.com", "racing-password-1")
                })
            }.also { start.countDown() }.map { it.get() }
        } finally {
            pool.shutdown()
        }

        assertEquals(1, results.count { it }, results.toString())
        assertEquals(1, accountJpaRepository.findAll().count { it.loginId == "racing_reviewer" && it.type == "REVIEWER" })
    }

    @Test
    @DisplayName("같은 계정의 저장이 겹쳐도(앞의 것이 커밋되기 전에 뒤의 것이 온다) 하나만 저장되고 나머지는 예외 없이 false를 받는다")
    fun overlappingInsertsDoNotFail() {
        // 충돌 대상을 login_id로만 적은 on conflict는 여기서 (type, email)의 유일 제약 위반으로 실패한다(#465).
        // 그 위반은 드물게 난다(로컬에서 겹친 insert의 3% 정도). 그래서 여러 번 되풀이한다.
        val pool = java.util.concurrent.Executors.newFixedThreadPool(6)
        try {
            repeat(60) { round ->
                val start = java.util.concurrent.CountDownLatch(1)
                val account = NewAccount("overlap_$round", AccountType.REVIEWER, "overlap$round@example.com", "hash")
                val results = (1..6).map {
                    pool.submit(java.util.concurrent.Callable {
                        start.await()
                        transactionTemplate.execute {
                            // 커밋을 늦춰서 다른 thread의 insert가 이 행이 커밋되기 전에 오게 한다.
                            accountRepository.appendIfAbsent(AccountId.generate(), account, java.time.Instant.now()).also { Thread.sleep(5) }
                        }
                    })
                }.also { start.countDown() }.map { it.get() }

                assertEquals(1, results.count { it == true }, results.toString())
                assertEquals(1, accountJpaRepository.findAll().count { it.loginId == "overlap_$round" })
            }
        } finally {
            pool.shutdown()
        }
    }

    @Test
    @DisplayName("그 아이디를 다른 타입의 계정이 쓰고 있으면 예외를 던지고 그 계정을 바꾸지 않는다")
    fun rejectsLoginIdOfOtherType() {
        signup("taken_member", "MEMBER", "taken@example.com")

        assertThrows(LoginIdTakenByOtherTypeException::class.java) {
            ensureReviewerAccount.execute("taken_member", "taken-reviewer@example.com", "reviewer-password-1")
        }
        assertEquals("MEMBER", accountJpaRepository.findByLoginId("taken_member")!!.type)
    }

    @Test
    @DisplayName("다른 심사자가 쓰는 이메일이면 예외를 던진다")
    fun rejectsDuplicateReviewerEmail() {
        assertThrows(DuplicateEmailException::class.java) {
            ensureReviewerAccount.execute("third_reviewer", "boot.reviewer@example.com", "third-password-1")
        }
        assertNull(accountJpaRepository.findByLoginId("third_reviewer"))
    }

    @Test
    @DisplayName("값이 가입 규칙에 맞지 않으면 예외를 던지고 만들지 않는다")
    fun rejectsInvalidValues() {
        assertThrows(InvalidSignupInputException::class.java) {
            ensureReviewerAccount.execute("short_pw", "short@example.com", "short")
        }
        assertThrows(InvalidSignupInputException::class.java) {
            ensureReviewerAccount.execute("Bad Id!", "bad@example.com", "long-enough-password")
        }
        assertThrows(InvalidSignupInputException::class.java) {
            ensureReviewerAccount.execute("bad_email", "not-an-email", "long-enough-password")
        }
        assertNull(accountJpaRepository.findByLoginId("short_pw"))
        assertNull(accountJpaRepository.findByLoginId("bad_email"))
    }

    private fun signup(loginId: String, type: String, email: String) {
        val body = """{"loginId":"$loginId","type":"$type","email":"$email","password":"member-password-1"}"""
        assertEquals(201, post("/accounts", body).statusCode())
    }

    private fun login(loginId: String, password: String): HttpResponse<String> =
        post("/login", """{"loginId":"$loginId","password":"$password"}""")

    private fun post(path: String, body: String): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString())
    }
}
