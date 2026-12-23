package com.esd.payment.api

import com.esd.outbox.OutboxInstantDeliverer
import com.esd.outbox.OutboxRelay
import com.esd.outbox.OutboxStore
import com.esd.payment.MySqlTestConfiguration
import com.esd.payment.application.CancelStalePayments
import com.esd.payment.api.PaymentClient.Companion.assertProblem
import com.esd.payment.api.PaymentClient.Companion.field
import com.esd.payment.api.PaymentClient.Companion.memberToken
import com.esd.payment.api.PaymentClient.Companion.newBuyer
import com.esd.payment.api.PaymentClient.Companion.number
import com.esd.payment.storage.PaymentJpaRepository
import com.esd.payment.storage.WalletEntryJpaRepository
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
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
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.support.TransactionTemplate

// 실제 포트에 서버를 띄운다. order 자리에는 가짜 서버(FakeOrder)를 세운다. 테스트마다 새 구매자와 새 주문을 쓴다.
@Tag("db")
@Import(MySqlTestConfiguration::class, FakeOrderConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PaymentApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val paymentJpaRepository: PaymentJpaRepository,
    @param:Autowired private val walletEntryJpaRepository: WalletEntryJpaRepository,
    @param:Autowired private val outboxStore: OutboxStore,
    @param:Autowired private val outboxRelay: OutboxRelay,
    @param:Autowired private val transactionTemplate: TransactionTemplate,
    @param:Autowired private val cancelStalePayments: CancelStalePayments,
    @param:Autowired private val outboxInstantDeliverer: OutboxInstantDeliverer,
    @param:Autowired private val jdbcClient: JdbcClient,
) {
    private val payment = PaymentClient(port)

    @BeforeEach
    fun resetFakes() = FakeOrder.reset()

    private fun balance(token: String): Long = number(payment.get("/wallet", token), "balance")

    // 그 주문의 outbox 행. 넣은 순서다.
    private fun outbox(orderId: String) = outboxStore.findByKey(orderId)

    // 그 주문의 outbox에서 가장 늦은 다음 시도 시각이 지날 때까지 기다린다.
    private fun awaitDue(orderId: String) {
        val latest = outbox(orderId).maxOf { it.nextAttemptAt }
        val wait = latest.toEpochMilli() - System.currentTimeMillis() + 50
        if (wait > 0) Thread.sleep(wait)
    }

    private fun entries(buyerId: String) = walletEntryJpaRepository.findAll().filter { it.accountId == buyerId }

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

        val saved = paymentJpaRepository.findById(id).orElseThrow()
        assertEquals(buyerId, saved.accountId)
        val sent = outbox(order.orderId).single()
        assertEquals("""{"orderId":"${order.orderId}","paymentId":"$id","outcome":"PAID"}""", sent.payload)
        assertNotNull(sent.publishedAt)
        val entry = entries(buyerId).single { it.type == "PAYMENT" }
        assertEquals(id, entry.paymentId)
        assertNull(entry.requestId)
        assertEquals(12000, entry.amount)
        assertEquals(8000, entry.balanceAfter)
    }

    @Test
    @DisplayName("admission에는 payment가 서명한 서비스 토큰과 결제 id, 구매자를 싣는다. 결과는 topic에 주문 id, 결제 id, 결과를 발행한다")
    fun callsOrderWithServiceToken() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)

        val id = field(payment.pay(order.orderId, buyer), "id")

        val admission = FakeOrder.requestsFor(order.orderId, "payment-admission").single()
        val result = FakeOrder.requestsFor(order.orderId, "payment-result").single()
        assertTrue(admission.body.contains("\"paymentId\":\"$id\"") && admission.body.contains("\"buyerId\":\"$buyerId\""), admission.body)
        assertEquals("""{"orderId":"${order.orderId}","paymentId":"$id","outcome":"PAID"}""", result.body)
        // Kafka로 가는 결과에는 서비스 토큰이 없다.
        assertNull(result.token)
        listOf(admission).forEach {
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
        val canceled = paymentJpaRepository.findAll().single { it.orderId == order.orderId }
        assertEquals("CANCELED", canceled.status)
        assertNotNull(outbox(order.orderId).single().publishedAt)

        payment.charge(10000, token = buyer)
        val paid = payment.pay(order.orderId, buyer)

        assertEquals(201, paid.statusCode(), paid.body())
        assertNotEquals(canceled.paymentId, field(paid, "id"))
        assertEquals(3000, balance(buyer))
        assertEquals("PAID", order.status)
    }

    @Test
    @DisplayName("충전한 적이 없는 계정의 결제는 409 잔액 부족이고 잔액 행을 만들지 않는다. 충전한 뒤 다시 결제하면 201이다")
    fun paysWithoutWallet() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        val order = FakeOrder.put(buyerId, 12000)

        val refused = payment.pay(order.orderId, buyer)

        assertProblem(refused, 409, "PAYMENT-010")
        assertEquals(0, jdbcClient.sql("select count(*) from wallet where account_id = :id").param("id", buyerId).query(Int::class.java).single())
        assertEquals(0, balance(buyer))
        assertEquals("PENDING", order.status)
        assertEquals("CANCELED", paymentJpaRepository.findAll().single { it.orderId == order.orderId }.status)

        payment.charge(12000, token = buyer)
        val paid = payment.pay(order.orderId, buyer)

        assertEquals(201, paid.statusCode(), paid.body())
        assertEquals(0, balance(buyer))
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
    @DisplayName("남이 이미 결제한 주문은 404이고 차감하지 않는다. 주인의 결제는 그대로다")
    fun othersPaidOrder() {
        val ownerId = newBuyer()
        val owner = memberToken(ownerId)
        payment.charge(20000, token = owner)
        val order = FakeOrder.put(ownerId, 12000)
        val paid = field(payment.pay(order.orderId, owner), "id")
        val otherId = newBuyer()
        val other = memberToken(otherId)
        payment.charge(20000, token = other)

        assertProblem(payment.pay(order.orderId, other), 404, "PAYMENT-007")

        assertEquals(20000, balance(other))
        assertEquals("PAID", order.status)
        assertEquals(paid, order.paymentId)
        assertEquals(200, payment.pay(order.orderId, owner).statusCode())
    }

    @Test
    @DisplayName("남이 내 주문 id로 만든 결제가 PROCESSING으로 남아 있어도 내 결제는 201이다")
    fun othersLeftoverDoesNotBlockOwner() {
        val ownerId = newBuyer()
        val owner = memberToken(ownerId)
        payment.charge(20000, token = owner)
        val order = FakeOrder.put(ownerId, 12000)
        val otherId = newBuyer()
        // order가 응답하지 못해 남의 결제가 구매자 확인 전에 끊긴다.
        FakeOrder.failAdmissionWith = 500
        assertProblem(payment.pay(order.orderId, memberToken(otherId)), 502, "PAYMENT-012")
        val leftover = paymentJpaRepository.findAll().single { it.orderId == order.orderId }
        assertEquals("PROCESSING", leftover.status)
        assertEquals(otherId, leftover.accountId)
        FakeOrder.failAdmissionWith = 0

        val response = payment.pay(order.orderId, owner)

        assertEquals(201, response.statusCode(), response.body())
        assertEquals(8000, balance(owner))
        assertEquals("PAID", order.status)
        assertEquals(field(response, "id"), order.paymentId)
    }

    @Test
    @DisplayName("admission 뒤에 끊겨 오래 PROCESSING으로 남은 결제를 취소하면 주문이 PENDING으로 돌아가고 다시 결제할 수 있다")
    fun cancelsStalePaymentAfterAdmission() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        // admission은 받았는데 payment가 차감 전에 끊긴 상태를 만든다.
        val stale = "pay_" + UUID.randomUUID().toString().replace("-", "")
        insertProcessing(stale, order.orderId, buyerId, Instant.now().minusSeconds(600))
        order.status = "PAYMENT_PROCESSING"
        order.paymentId = stale

        val canceled = cancelStalePayments.execute()

        assertTrue(canceled >= 1, canceled.toString())
        assertEquals("CANCELED", paymentJpaRepository.findById(stale).orElseThrow().status)
        val sent = outbox(order.orderId).single()
        assertEquals("""{"orderId":"${order.orderId}","paymentId":"$stale","outcome":"CANCELED"}""", sent.payload)
        outboxInstantDeliverer.awaitIdle(Duration.ofSeconds(10))
        FakeOrder.awaitConsumed(sent.id)
        assertEquals("PENDING", order.status)
        assertEquals(20000, balance(buyer))

        val response = payment.pay(order.orderId, buyer)
        assertEquals(201, response.statusCode(), response.body())
        assertNotEquals(stale, field(response, "id"))
        assertEquals(8000, balance(buyer))
    }

    @Test
    @DisplayName("오래되지 않은 PROCESSING 결제, 끝난 결제, 다른 트랜잭션이 잠근 결제는 취소하지 않는다")
    fun keepsPaymentsThatAreNotStale() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(50000, token = buyer)
        val paidOrder = FakeOrder.put(buyerId, 12000)
        val paid = field(payment.pay(paidOrder.orderId, buyer), "id")
        jdbcClient.sql("update payment set created_at = created_at - interval 10 minute where id = :id").param("id", paid).update()
        val fresh = "pay_" + UUID.randomUUID().toString().replace("-", "")
        insertProcessing(fresh, FakeOrder.put(buyerId, 1000).orderId, buyerId, Instant.now().minusSeconds(60))
        val locked = "pay_" + UUID.randomUUID().toString().replace("-", "")
        insertProcessing(locked, FakeOrder.put(buyerId, 1000).orderId, buyerId, Instant.now().minusSeconds(600))

        // 처리 중인 결제처럼 행을 잠근 채로 취소를 실행한다.
        transactionTemplate.execute {
            paymentJpaRepository.findForUpdate(locked)
            Executors.newSingleThreadExecutor().let { other ->
                try {
                    other.submit(Callable { cancelStalePayments.execute() }).get()
                } finally {
                    other.shutdown()
                }
            }
        }

        assertEquals("PAID", paymentJpaRepository.findById(paid).orElseThrow().status)
        assertEquals("PROCESSING", paymentJpaRepository.findById(fresh).orElseThrow().status)
        assertEquals("PROCESSING", paymentJpaRepository.findById(locked).orElseThrow().status)

        // 잠금이 풀리면 다음 회차가 취소한다. 뒤 테스트에 남지 않게 여기서 정리한다.
        cancelStalePayments.execute()
        assertEquals("CANCELED", paymentJpaRepository.findById(locked).orElseThrow().status)
    }

    private fun insertProcessing(paymentId: String, orderId: String, accountId: String, createdAt: Instant) {
        jdbcClient.sql(
            """
            insert into payment (id, order_id, account_id, method, status, created_at)
            values (:id, :orderId, :accountId, 'WALLET', 'PROCESSING', :createdAt)
            """,
        ).param("id", paymentId).param("orderId", orderId).param("accountId", accountId)
            .param("createdAt", java.sql.Timestamp.from(createdAt)).update()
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
        val pending = paymentJpaRepository.findAll().single { it.orderId == order.orderId }
        assertEquals("PROCESSING", pending.status)

        FakeOrder.failAdmissionWith = 0
        val paid = payment.pay(order.orderId, buyer)

        assertEquals(201, paid.statusCode(), paid.body())
        assertEquals(pending.paymentId, field(paid, "id"))
        assertEquals(8000, balance(buyer))
    }

    @Test
    @DisplayName("차감한 뒤 결과 발행에 실패해도 201이다. 결과는 outbox에 남고 relay가 전달해 주문이 PAID가 된다")
    fun relayDeliversPaidResult() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        FakeOrder.failResultWith = 500

        val paid = payment.pay(order.orderId, buyer)

        assertEquals(201, paid.statusCode(), paid.body())
        assertEquals(8000, balance(buyer))
        assertEquals("PAYMENT_PROCESSING", order.status)
        val pending = outbox(order.orderId).single()
        assertEquals("PAYMENT_RESULT", pending.type)
        assertEquals(1, pending.attempts)
        assertNull(pending.publishedAt)

        // 다음 시도 시각 전에는 relay가 집지 않는다.
        FakeOrder.failResultWith = 0
        outboxRelay.run()
        assertEquals("PAYMENT_PROCESSING", order.status)

        awaitDue(order.orderId)
        outboxRelay.run()

        assertEquals("PAID", order.status)
        assertEquals(field(paid, "id"), order.paymentId)
        val published = outbox(order.orderId).single()
        assertEquals(2, published.attempts)
        assertNotNull(published.publishedAt)
        assertEquals(8000, balance(buyer))
    }

    @Test
    @DisplayName("결과 발행에 실패한 결제를 다시 요청하면 200이다. 요청은 결과를 다시 발행하지 않고, relay가 발행한다")
    fun replayLeavesPaidResultToRelay() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        FakeOrder.failResultWith = 500
        val paid = payment.pay(order.orderId, buyer)

        // 여전히 발행하지 못해도 이미 결제한 주문은 200이다.
        assertEquals(200, payment.pay(order.orderId, buyer).statusCode())
        assertEquals("PAYMENT_PROCESSING", order.status)

        FakeOrder.failResultWith = 0
        val again = payment.pay(order.orderId, buyer)

        assertEquals(200, again.statusCode(), again.body())
        assertEquals(paid.body(), again.body())
        assertEquals(8000, balance(buyer))
        assertEquals("PAYMENT_PROCESSING", order.status)
        assertEquals(1, outbox(order.orderId).single().attempts)

        awaitDue(order.orderId)
        outboxRelay.run()

        assertEquals("PAID", order.status)
        assertNotNull(outbox(order.orderId).single().publishedAt)
    }

    @Test
    @DisplayName("잔액 부족의 취소가 order에 전달되지 않았어도 다시 결제할 수 있다. order가 주문을 새 결제로 바꿔 잡고, 늦게 온 취소는 주문을 바꾸지 않는다")
    fun paysAgainBeforeCanceledResultIsDelivered() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(5000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        FakeOrder.failResultWith = 500

        assertProblem(payment.pay(order.orderId, buyer), 409, "PAYMENT-010")
        // 취소가 발행되지 못했다. 주문이 아직 앞 결제의 몫으로 잡혀 있다.
        val canceled = paymentJpaRepository.findAll().single { it.orderId == order.orderId }.paymentId
        assertEquals("PAYMENT_PROCESSING", order.status)
        assertEquals(canceled, order.paymentId)
        // 첫 결제는 대신할 앞 결제가 없다.
        assertTrue(FakeOrder.requestsFor(order.orderId, "payment-admission").single().body.contains("\"replaces\":[]"))

        payment.charge(10000, token = buyer)
        val paid = payment.pay(order.orderId, buyer)

        // 취소의 전달을 기다리지 않는다. 새 결제의 admission이 앞 결제를 대신한다고 알린다.
        assertEquals(201, paid.statusCode(), paid.body())
        assertNotEquals(canceled, field(paid, "id"))
        assertTrue(FakeOrder.requestsFor(order.orderId, "payment-admission").last().body.contains("\"replaces\":[\"$canceled\"]"))
        assertEquals(3000, balance(buyer))
        assertEquals(field(paid, "id"), order.paymentId)
        assertEquals(listOf("CANCELED", "PAID"), outbox(order.orderId).map { Regex("\"outcome\":\"(\\w+)\"").find(it.payload)!!.groupValues[1] })
        assertTrue(outbox(order.orderId).all { it.publishedAt == null })

        // broker가 돌아오면 relay가 넣은 순서대로 발행한다. 앞 결제의 CANCELED는 주문을 되돌리지 않고, PAID가 주문을 끝낸다.
        FakeOrder.failResultWith = 0
        awaitDue(order.orderId)
        outboxRelay.run()

        assertTrue(outbox(order.orderId).all { it.publishedAt != null })
        assertEquals("PAID", order.status)
        assertEquals(field(paid, "id"), order.paymentId)
    }

    @Test
    @DisplayName("결제를 두 번 취소한 뒤에는 취소된 결제를 모두 대신한다고 알린다. 최근 것부터다")
    fun replacesAllCanceledPayments() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(5000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)

        assertProblem(payment.pay(order.orderId, buyer), 409, "PAYMENT-010")
        assertProblem(payment.pay(order.orderId, buyer), 409, "PAYMENT-010")
        payment.charge(10000, token = buyer)
        val paid = payment.pay(order.orderId, buyer)

        assertEquals(201, paid.statusCode(), paid.body())
        val canceled = paymentJpaRepository.findAll().filter { it.orderId == order.orderId && it.status == "CANCELED" }.sortedBy { it.createdAt }
        val admissions = FakeOrder.requestsFor(order.orderId, "payment-admission").map { it.body }
        assertEquals(2, canceled.size)
        assertEquals(3, admissions.size)
        assertTrue(admissions[1].contains("\"replaces\":[\"${canceled[0].paymentId}\"]"), admissions[1])
        assertTrue(admissions[2].contains("\"replaces\":[\"${canceled[1].paymentId}\",\"${canceled[0].paymentId}\"]"), admissions[2])
        assertEquals("PAID", order.status)
    }

    @Test
    @DisplayName("앞 결제의 취소가 order에 반영되기 전에, 다음 결제가 order에 닿지 못하고 자동 취소돼도 그다음 결제는 된다 (#517)")
    fun paysAfterAnUnadmittedPaymentWasCanceledMeanwhile() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(5000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        FakeOrder.failResultWith = 500

        // A: 잔액 부족으로 취소. 취소가 발행되지 못해 주문은 A의 몫으로 남는다.
        assertProblem(payment.pay(order.orderId, buyer), 409, "PAYMENT-010")
        val a = paymentJpaRepository.findAll().single { it.orderId == order.orderId }.paymentId
        assertEquals(a, order.paymentId)
        // A가 B보다 먼저 만들어진 것이 되게 한다. B는 자동 취소되도록 10분 전에 만든 것으로 넣는다.
        jdbcClient.sql("update payment set created_at = created_at - interval 20 minute where id = :id").param("id", a).update()

        // B: 만들기만 하고 order에 닿기 전에 끊겼다. 오래 PROCESSING으로 남아 자동 취소된다.
        val b = "pay_" + UUID.randomUUID().toString().replace("-", "")
        insertProcessing(b, order.orderId, buyerId, Instant.now().minusSeconds(600))
        cancelStalePayments.execute()
        assertEquals("CANCELED", paymentJpaRepository.findById(b).orElseThrow().status)
        assertEquals(a, order.paymentId)

        // C: 가장 최근에 취소된 것은 B지만 주문을 잡은 것은 A다. 둘 다 보내므로 order가 바꿔 잡는다.
        payment.charge(10000, token = buyer)
        val paid = payment.pay(order.orderId, buyer)

        assertEquals(201, paid.statusCode(), paid.body())
        assertEquals(field(paid, "id"), order.paymentId)
        val last = FakeOrder.requestsFor(order.orderId, "payment-admission").last().body
        // 최근 것부터다. 맨 앞(B)만 보는 구현이면 위에서 409로 끝난다.
        assertTrue(last.contains("\"replaces\":[\"$b\",\"$a\"]"), last)
    }

    @Test
    @DisplayName("같은 key의 앞선 것이 전달되지 않으면 뒤의 것을 보내지 않는다. 다른 key는 막지 않는다")
    fun keepsOrderWithinKey() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        payment.charge(50000, token = buyer)
        val blocked = FakeOrder.put(buyerId, 12000)
        val other = FakeOrder.put(buyerId, 12000)
        FakeOrder.failResultWith = 500
        payment.pay(blocked.orderId, buyer)
        payment.pay(other.orderId, buyer)
        // blocked 주문의 key에 뒤따르는 한 건을 더 넣는다.
        // transaction 밖에서 넣는다. transaction 안에서 넣으면 commit 직후 library가 그 key를 바로 전달해 본다.
        outboxStore.append(
            "PAYMENT_RESULT",
            blocked.orderId,
            """{"orderId":"${blocked.orderId}","paymentId":"pay_${"0".repeat(32)}","outcome":"CANCELED"}""",
            Instant.now(),
        )

        // 앞선 것은 다음 시도 시각 전이다. 뒤의 것은 시각이 됐어도 집지 않는다.
        outboxRelay.run()
        assertEquals(listOf(1, 0), outbox(blocked.orderId).map { it.attempts })

        FakeOrder.failResultWith = 0
        awaitDue(blocked.orderId)
        outboxRelay.run()

        assertEquals("PAID", blocked.status)
        assertEquals("PAID", other.status)
        val rows = outbox(blocked.orderId)
        assertNotNull(rows[0].publishedAt)
        // 뒤의 것도 발행된다. Kafka에는 받는 쪽의 거절이 없다. 그 주문은 이미 PAID라 order가 읽고 넘긴다.
        assertNotNull(rows[1].publishedAt)
        assertEquals("PAID", blocked.status)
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
