package com.esd.payment.api

import com.esd.payment.PostgresTestConfiguration
import com.esd.payment.api.PaymentClient.Companion.assertProblem
import com.esd.payment.api.PaymentClient.Companion.field
import com.esd.payment.api.PaymentClient.Companion.memberToken
import com.esd.payment.api.PaymentClient.Companion.newBuyer
import com.esd.payment.api.PaymentClient.Companion.number
import com.esd.payment.storage.WalletEntryJpaRepository
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 실제 포트에 서버를 띄운다. 테스트마다 새 구매자를 써서 잔액이 섞이지 않게 한다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WalletApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val walletEntryJpaRepository: WalletEntryJpaRepository,
) {
    private val payment = PaymentClient(port)

    @Test
    @DisplayName("한 번도 충전하지 않은 계정의 잔액은 0이다")
    fun startsWithZeroBalance() {
        val response = payment.get("/wallet", memberToken(newBuyer()))

        assertEquals(200, response.statusCode(), response.body())
        assertEquals("""{"balance":0}""", response.body())
    }

    @Test
    @DisplayName("충전하면 201이고 잔액이 늘고 원장에 한 줄이 남는다")
    fun charges() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        val requestId = UUID.randomUUID().toString()

        val first = payment.charge(10000, requestId, buyer)
        val second = payment.charge(5000, token = buyer)

        assertEquals(201, first.statusCode(), first.body())
        val id = field(first, "id")
        assertTrue(Regex("^wle_[0-9a-f]{32}$").matches(id), id)
        assertEquals(requestId, field(first, "requestId"))
        assertEquals(10000, number(first, "amount"))
        assertEquals(10000, number(first, "balanceAfter"))
        assertEquals(15000, number(second, "balanceAfter"))
        assertEquals(15000, number(payment.get("/wallet", buyer), "balance"))
        assertTrue(!first.body().contains("usr_"), first.body())

        val saved = walletEntryJpaRepository.findById(id).orElseThrow()
        assertEquals(buyerId, saved.accountId)
        assertEquals("CHARGE", saved.type)
        assertEquals(10000, saved.amount)
        assertEquals(10000, saved.balanceAfter)
        assertEquals(Instant.parse(field(first, "createdAt")), saved.createdAt)
    }

    @Test
    @DisplayName("같은 requestId로 다시 요청하면 200으로 같은 충전을 응답하고 잔액은 그대로다")
    fun replaysSameRequest() {
        val buyer = memberToken(newBuyer())
        val requestId = UUID.randomUUID().toString()
        val first = payment.charge(10000, requestId, buyer)
        payment.charge(3000, token = buyer)

        val again = payment.charge(10000, requestId.uppercase(), buyer)

        assertEquals(200, again.statusCode(), again.body())
        assertEquals(first.body(), again.body())
        assertEquals(13000, number(payment.get("/wallet", buyer), "balance"))
    }

    @Test
    @DisplayName("같은 requestId로 다른 금액을 요청하면 409이고 잔액은 그대로다")
    fun rejectsReusedRequestId() {
        val buyer = memberToken(newBuyer())
        val requestId = UUID.randomUUID().toString()
        payment.charge(10000, requestId, buyer)

        assertProblem(payment.charge(20000, requestId, buyer), 409, "PAYMENT-004")
        assertEquals(10000, number(payment.get("/wallet", buyer), "balance"))
    }

    @Test
    @DisplayName("멱등 키와 잔액은 계정마다 따로다")
    fun scopesToAccount() {
        val a = memberToken(newBuyer())
        val b = memberToken(newBuyer())
        val requestId = UUID.randomUUID().toString()

        assertEquals(201, payment.charge(10000, requestId, a).statusCode())
        assertEquals(201, payment.charge(20000, requestId, b).statusCode())

        assertEquals(10000, number(payment.get("/wallet", a), "balance"))
        assertEquals(20000, number(payment.get("/wallet", b), "balance"))
    }

    @Test
    @DisplayName("같은 requestId의 충전이 동시에 와도 한 번만 충전된다")
    fun chargesOnceForConcurrentSameRequests() {
        val buyer = memberToken(newBuyer())
        val requestId = UUID.randomUUID().toString()
        val executor = Executors.newFixedThreadPool(6)

        val responses = try {
            executor.invokeAll((1..6).map { Callable { payment.charge(10000, requestId, buyer) } }).map { it.get() }
        } finally {
            executor.shutdown()
        }

        assertEquals(1, responses.count { it.statusCode() == 201 }, responses.map { it.statusCode() }.toString())
        assertEquals(5, responses.count { it.statusCode() == 200 }, responses.map { it.statusCode() }.toString())
        assertEquals(1, responses.map { it.body() }.toSet().size)
        assertEquals(10000, number(payment.get("/wallet", buyer), "balance"))
    }

    @Test
    @DisplayName("다른 requestId의 충전이 동시에 와도 잔액은 모두 더한 값이다. 첫 충전이어도 같다")
    fun sumsConcurrentCharges() {
        val buyer = memberToken(newBuyer())
        val executor = Executors.newFixedThreadPool(8)

        val responses = try {
            executor.invokeAll((1..8).map { Callable { payment.charge(1000, token = buyer) } }).map { it.get() }
        } finally {
            executor.shutdown()
        }

        assertEquals(8, responses.count { it.statusCode() == 201 }, responses.map { it.statusCode() }.toString())
        assertEquals((1..8).map { it * 1000L }.toSet(), responses.map { number(it, "balanceAfter") }.toSet())
        assertEquals(8000, number(payment.get("/wallet", buyer), "balance"))
    }

    @Test
    @DisplayName("잔액이 상한을 넘는 충전은 409이고 잔액은 그대로다")
    fun rejectsOverLimit() {
        val buyer = memberToken(newBuyer())
        repeat(10) { assertEquals(201, payment.charge(1_000_000, token = buyer).statusCode()) }

        assertProblem(payment.charge(1000, token = buyer), 409, "PAYMENT-005")
        assertEquals(10_000_000, number(payment.get("/wallet", buyer), "balance"))
    }

    @Test
    @DisplayName("입력이 규칙에 맞지 않으면 400이고 잔액은 그대로다")
    fun rejectsInvalidInput() {
        val buyer = memberToken(newBuyer())
        val requestId = UUID.randomUUID().toString()
        val invalid = listOf(
            """{"amount":10000}""",
            """{"requestId":"$requestId"}""",
            """{"requestId":"not-a-uuid","amount":10000}""",
            """{"requestId":"$requestId","amount":999}""",
            """{"requestId":"$requestId","amount":1000001}""",
            """{"requestId":"$requestId","amount":0}""",
            """{"requestId":"$requestId","amount":-10000}""",
        )

        invalid.forEach { assertProblem(payment.post("/wallet/charges", it, buyer), 400, "PAYMENT-003") }
        assertProblem(payment.post("/wallet/charges", """{"requestId":"$requestId","amount":"abc"}""", buyer), 400, "PAYMENT-900")
        assertProblem(payment.post("/wallet/charges", "{", buyer), 400, "PAYMENT-900")
        assertEquals(0, number(payment.get("/wallet", buyer), "balance"))
    }

    @Test
    @DisplayName("내부 토큰이 없거나 틀리면 401이다")
    fun rejectsUnauthenticated() {
        assertProblem(payment.get("/wallet", token = null), 401, "PAYMENT-001")
        assertProblem(payment.get("/wallet", token = "not-a-jwt"), 401, "PAYMENT-001")
        assertProblem(payment.get("/wallet", token = InternalTokens.sign(audience = listOf("order"))), 401, "PAYMENT-001")
        assertProblem(payment.charge(10000, token = null), 401, "PAYMENT-001")
    }

    @Test
    @DisplayName("구매자(MEMBER)가 아닌 계정과 다른 서비스는 403이다")
    fun rejectsNonMembers() {
        val others = listOf(
            InternalTokens.sign(accountType = "CREATOR"),
            InternalTokens.sign(accountType = "REVIEWER"),
            InternalTokens.signService(),
        )

        others.forEach {
            assertProblem(payment.get("/wallet", it), 403, "PAYMENT-002")
            assertProblem(payment.charge(10000, token = it), 403, "PAYMENT-002")
        }
    }

    @Test
    @DisplayName("규칙에 적지 않은 경로는 구매자에게도 403이다")
    fun deniesUnlistedPaths() {
        assertProblem(payment.get("/orders"), 403, "PAYMENT-002")
        assertProblem(payment.get("/internal/anything"), 403, "PAYMENT-002")
        assertProblem(payment.get("/actuator/env"), 403, "PAYMENT-002")
    }
}
