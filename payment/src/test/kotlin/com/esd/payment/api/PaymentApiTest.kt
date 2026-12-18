package com.esd.payment.api

import com.esd.payment.PostgresTestConfiguration
import com.esd.payment.api.PaymentClient.Companion.assertProblem
import com.esd.payment.api.PaymentClient.Companion.field
import com.esd.payment.api.PaymentClient.Companion.memberToken
import com.esd.payment.api.PaymentClient.Companion.newBuyer
import com.esd.payment.api.PaymentClient.Companion.number
import com.esd.payment.storage.PaymentRepository
import com.esd.payment.storage.WalletEntryRepository
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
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

// 실제 포트에 서버를 띄운다. order 자리에는 가짜 서버(FakeOrder)를 세운다. 테스트마다 새 구매자와 새 주문을 쓴다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeOrderConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PaymentApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val paymentRepository: PaymentRepository,
    @param:Autowired private val walletEntryRepository: WalletEntryRepository,
) {
    private val payment = PaymentClient(port)

    @BeforeEach
    fun resetFakes() = FakeOrder.reset()

    private fun balance(token: String): Long = number(payment.get("/wallet", token), "balance")

    private fun entries(buyerId: String) = walletEntryRepository.findAll().filter { it.accountId == buyerId }

    @Test
    @DisplayName("결제하면 201이고 잔액이 줄고 원장에 한 줄이 남고 주문이 PAID가 된다")
    fun pays() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)

        val response = payment.pay(order.orderId, buyer)

        assertEquals(201, response.statusCode(), response.body())
        val id = field(response, "id")
        assertTrue(Regex("^pay_[0-9a-f]{32}$").matches(id), id)
        assertEquals(order.orderId, field(response, "orderId"))
        assertEquals("WALLET", field(response, "method"))
        assertEquals(12000, number(response, "amount"))
        assertEquals("KRW", field(response, "currency"))
        assertEquals("PAID", field(response, "status"))
        assertTrue(!response.body().contains("usr_"), response.body())
        assertEquals(8000, balance(buyer))
        assertEquals("PAID", order.status)
        assertEquals(id, order.paymentId)

        val saved = paymentRepository.findById(id).orElseThrow()
        assertEquals(buyerId, saved.accountId)
        assertTrue(saved.resultSent)
        val entry = entries(buyerId).single { it.type == "PAYMENT" }
        assertEquals(id, entry.paymentId)
        assertNull(entry.requestId)
        assertEquals(12000, entry.amount)
        assertEquals(8000, entry.balanceAfter)
    }

    @Test
    @DisplayName("order를 호출할 때 payment가 서명한 서비스 토큰과 결제 id, 구매자를 싣는다")
    fun callsOrderWithServiceToken() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)

        val id = field(payment.pay(order.orderId, buyer), "id")

        val admission = FakeOrder.requestsFor(order.orderId, "payment-admission").single()
        val result = FakeOrder.requestsFor(order.orderId, "payment-result").single()
        assertTrue(admission.body.contains("\"paymentId\":\"$id\"") && admission.body.contains("\"buyerId\":\"$buyerId\""), admission.body)
        assertTrue(result.body.contains("\"paymentId\":\"$id\"") && result.body.contains("\"outcome\":\"PAID\""), result.body)
        listOf(admission, result).forEach {
            val jwt = SignedJWT.parse(it.token)
            assertTrue(jwt.verify(MACVerifier(Base64.getDecoder().decode("cGF5bWVudC1rZXktcGF5bWVudC1rZXktcGF5bWVudC0="))))
            assertEquals("payment-key-1", jwt.header.keyID)
            assertEquals("payment", jwt.jwtClaimsSet.issuer)
            assertEquals(listOf("order"), jwt.jwtClaimsSet.audience)
            assertNull(jwt.jwtClaimsSet.subject)
        }
    }

    @Test
    @DisplayName("이미 결제한 주문을 다시 결제하면 200으로 같은 결제를 응답하고 다시 차감하지 않는다")
    fun replaysPaidOrder() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        val first = payment.pay(order.orderId, buyer)

        val again = payment.pay(order.orderId, buyer)

        assertEquals(200, again.statusCode(), again.body())
        assertEquals(first.body(), again.body())
        assertEquals(8000, balance(buyer))
        assertEquals(1, entries(buyerId).count { it.type == "PAYMENT" })
        assertEquals(1, FakeOrder.requestsFor(order.orderId, "payment-admission").size)
    }

    @Test
    @DisplayName("잔액이 부족하면 409이고 차감하지 않고 주문은 PENDING으로 돌아간다. 충전한 뒤 다시 결제하면 새 결제로 201이다")
    fun insufficientBalanceThenRetry() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(5000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)

        val refused = payment.pay(order.orderId, buyer)

        assertProblem(refused, 409, "PAYMENT-010")
        assertEquals(5000, balance(buyer))
        assertEquals("PENDING", order.status)
        assertNull(order.paymentId)
        val canceled = paymentRepository.findAll().single { it.orderId == order.orderId }
        assertEquals("CANCELED", canceled.status)
        assertTrue(canceled.resultSent)

        payment.charge(10000, token = buyer)
        val paid = payment.pay(order.orderId, buyer)

        assertEquals(201, paid.statusCode(), paid.body())
        assertNotEquals(canceled.paymentId, field(paid, "id"))
        assertEquals(3000, balance(buyer))
        assertEquals("PAID", order.status)
    }

    @Test
    @DisplayName("없는 주문과 남의 주문은 404이고 차감하지 않는다")
    fun unknownOrder() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val others = FakeOrder.put(newBuyer(), 12000)

        assertProblem(payment.pay("ord_" + "0".repeat(32), buyer), 404, "PAYMENT-007")
        assertProblem(payment.pay(others.orderId, buyer), 404, "PAYMENT-007")

        assertEquals(20000, balance(buyer))
        assertEquals("PENDING", others.status)
    }

    @Test
    @DisplayName("남이 이미 결제한 주문은 order를 호출하지 않고 404다")
    fun othersPaidOrder() {
        val ownerId = newBuyer()
        val owner = memberToken(ownerId)
        payment.charge(20000, token = owner)
        val order = FakeOrder.put(ownerId, 12000)
        payment.pay(order.orderId, owner)
        val calls = FakeOrder.received.size

        assertProblem(payment.pay(order.orderId, memberToken(newBuyer())), 404, "PAYMENT-007")
        assertEquals(calls, FakeOrder.received.size)
    }

    @Test
    @DisplayName("만료된 주문은 409(PAYMENT-008), 끝난 주문은 409(PAYMENT-009)이고 차감하지 않는다. 남의 시도가 주인의 결제를 막지 않는다")
    fun refusedByOrder() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(50000, token = buyer)
        val expired = FakeOrder.put(buyerId, 12000, status = "EXPIRED")
        val failed = FakeOrder.put(buyerId, 12000, status = "FAILED")
        val mine = FakeOrder.put(buyerId, 12000)

        assertProblem(payment.pay(expired.orderId, buyer), 409, "PAYMENT-008")
        assertProblem(payment.pay(failed.orderId, buyer), 409, "PAYMENT-009")
        assertProblem(payment.pay(mine.orderId, memberToken(newBuyer())), 404, "PAYMENT-007")
        assertEquals(50000, balance(buyer))

        assertEquals(201, payment.pay(mine.orderId, buyer).statusCode())
    }

    @Test
    @DisplayName("admission에서 order가 응답하지 못하면 502이고 차감하지 않는다. 다시 요청하면 같은 결제로 201이다")
    fun orderDownOnAdmission() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        FakeOrder.failAdmissionWith = 500

        assertProblem(payment.pay(order.orderId, buyer), 502, "PAYMENT-012")
        assertEquals(20000, balance(buyer))
        val pending = paymentRepository.findAll().single { it.orderId == order.orderId }
        assertEquals("PROCESSING", pending.status)

        FakeOrder.failAdmissionWith = 0
        val paid = payment.pay(order.orderId, buyer)

        assertEquals(201, paid.statusCode(), paid.body())
        assertEquals(pending.paymentId, field(paid, "id"))
        assertEquals(8000, balance(buyer))
    }

    @Test
    @DisplayName("차감한 뒤 결과 전달에 실패하면 502다. 다시 요청하면 다시 차감하지 않고 결과를 전달한 뒤 200이다")
    fun resendsPaidResult() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        FakeOrder.failResultWith = 500

        assertProblem(payment.pay(order.orderId, buyer), 502, "PAYMENT-012")
        assertEquals(8000, balance(buyer))
        assertEquals("PAYMENT_PROCESSING", order.status)
        val paid = paymentRepository.findAll().single { it.orderId == order.orderId }
        assertEquals("PAID", paid.status)
        assertTrue(!paid.resultSent)

        FakeOrder.failResultWith = 0
        val again = payment.pay(order.orderId, buyer)

        assertEquals(200, again.statusCode(), again.body())
        assertEquals(paid.paymentId, field(again, "id"))
        assertEquals(8000, balance(buyer))
        assertEquals("PAID", order.status)
        assertTrue(paymentRepository.findById(paid.paymentId).orElseThrow().resultSent)
    }

    @Test
    @DisplayName("잔액 부족의 취소를 전달하지 못해도 409다. 다음 요청이 취소를 먼저 전달하고 새 결제로 결제한다")
    fun resendsCanceledResult() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(5000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        FakeOrder.failResultWith = 500

        assertProblem(payment.pay(order.orderId, buyer), 409, "PAYMENT-010")
        assertEquals("PAYMENT_PROCESSING", order.status)
        // 주문이 아직 잡혀 있고 전달이 또 실패하면 새 결제를 만들지 않는다.
        assertProblem(payment.pay(order.orderId, buyer), 502, "PAYMENT-012")
        assertEquals(1, paymentRepository.findAll().count { it.orderId == order.orderId })

        FakeOrder.failResultWith = 0
        payment.charge(10000, token = buyer)
        val paid = payment.pay(order.orderId, buyer)

        assertEquals(201, paid.statusCode(), paid.body())
        assertEquals(3000, balance(buyer))
        assertEquals("PAID", order.status)
        assertEquals(field(paid, "id"), order.paymentId)
    }

    @Test
    @DisplayName("같은 주문의 결제가 동시에 와도 한 번만 차감한다. 하나는 201, 나머지는 200이다")
    fun concurrentSameOrder() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(50000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)

        val pool = Executors.newFixedThreadPool(6)
        val responses = try {
            pool.invokeAll((1..6).map { Callable { payment.pay(order.orderId, buyer) } }).map { it.get() }
        } finally {
            pool.shutdown()
        }

        assertEquals(listOf(200, 200, 200, 200, 200, 201), responses.map { it.statusCode() }.sorted(), responses.map { it.body() }.toString())
        assertEquals(1, responses.map { field(it, "id") }.toSet().size)
        assertEquals(38000, balance(buyer))
        assertEquals(1, entries(buyerId).count { it.type == "PAYMENT" })
        assertEquals("PAID", order.status)
    }

    @Test
    @DisplayName("한 계정의 두 주문 결제가 동시에 와도 잔액만큼만 결제된다. 하나는 201, 하나는 잔액 부족이다")
    fun concurrentDifferentOrders() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(15000, token = buyer)
        val orders = listOf(FakeOrder.put(buyerId, 12000), FakeOrder.put(buyerId, 12000))

        val pool = Executors.newFixedThreadPool(2)
        val responses = try {
            pool.invokeAll(orders.map { Callable { payment.pay(it.orderId, buyer) } }).map { it.get() }
        } finally {
            pool.shutdown()
        }

        assertEquals(listOf(201, 409), responses.map { it.statusCode() }.sorted(), responses.map { it.body() }.toString())
        assertEquals(3000, balance(buyer))
        assertEquals(listOf("PAID", "PENDING"), orders.map { it.status }.sorted())
    }

    @Test
    @DisplayName("order가 KRW가 아닌 금액을 응답하면 502이고 차감하지 않는다")
    fun rejectsOtherCurrency() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000, currency = "USD")

        assertProblem(payment.pay(order.orderId, buyer), 502, "PAYMENT-012")
        assertEquals(20000, balance(buyer))
    }

    @Test
    @DisplayName("orderId가 없거나 주문 id가 아니면 400이고 order를 호출하지 않는다")
    fun invalidRequest() {
        val calls = FakeOrder.received.size

        assertProblem(payment.post("/payments", "{}"), 400, "PAYMENT-006")
        assertProblem(payment.pay("order-1"), 400, "PAYMENT-006")
        assertProblem(payment.pay("ORD_" + "A".repeat(32)), 400, "PAYMENT-006")

        assertEquals(calls, FakeOrder.received.size)
    }

    @Test
    @DisplayName("내 결제를 조회하면 200이다. 남의 결제, 없는 결제, 형식이 틀린 id는 404다")
    fun getsPayment() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        val paid = payment.pay(order.orderId, buyer)
        val id = field(paid, "id")

        val response = payment.get("/payments/$id", buyer)

        assertEquals(200, response.statusCode(), response.body())
        assertEquals(paid.body(), response.body())
        assertProblem(payment.get("/payments/$id", memberToken(newBuyer())), 404, "PAYMENT-011")
        assertProblem(payment.get("/payments/pay_" + "0".repeat(32), buyer), 404, "PAYMENT-011")
        assertProblem(payment.get("/payments/abc", buyer), 404, "PAYMENT-011")
    }

    @Test
    @DisplayName("토큰이 없으면 401, 구매자가 아니면 403이다")
    fun requiresMember() {
        val order = "ord_" + "0".repeat(32)

        assertProblem(payment.pay(order, token = null), 401, "PAYMENT-001")
        assertProblem(payment.pay(order, InternalTokens.sign(accountType = "CREATOR")), 403, "PAYMENT-002")
        assertProblem(payment.get("/payments/pay_" + "0".repeat(32), InternalTokens.signService()), 403, "PAYMENT-002")
    }
}
