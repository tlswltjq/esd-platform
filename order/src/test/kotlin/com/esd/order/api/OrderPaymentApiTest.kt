package com.esd.order.api

import com.esd.order.MySqlTestConfiguration
import com.esd.order.TestKafka
import com.esd.order.api.OrderClient.Companion.assertProblem
import com.esd.order.api.OrderClient.Companion.field
import com.esd.order.api.OrderClient.Companion.memberToken
import com.esd.order.storage.KafkaOutboxSender
import com.esd.outbox.OutboxStore
import java.net.http.HttpResponse
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.sql.DataSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import tools.jackson.databind.json.JsonMapper

// payment가 호출하는 결제용 내부 API(admission)와 Kafka로 받는 결제 결과.
// admission은 테스트가 payment의 키로 서명한 서비스 토큰을 싣는다. 결제 결과는 테스트가 embedded broker에 발행한다.
@Tag("db")
@Import(MySqlTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderPaymentApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val dataSource: DataSource,
    @param:Autowired private val outboxStore: OutboxStore,
    @param:Autowired private val jsonMapper: JsonMapper,
) {
    private val order = OrderClient(port)
    private val payment = InternalTokens.signPayment()

    private companion object {
        const val TOPIC = PaymentResultConsumer.TOPIC
    }

    @BeforeEach
    fun resetFakes() = FakeCatalog.reset()

    @Test
    @DisplayName("admission은 주문을 PAYMENT_PROCESSING으로 바꾸고 주문의 금액을 응답한다. 같은 요청을 다시 받으면 같은 응답이다")
    fun admitsPendingOrder() {
        val placed = place("pay-admit-1")
        val paymentId = newPaymentId()

        val first = admit(placed, paymentId)
        val again = admit(placed, paymentId)

        assertEquals(200, first.statusCode(), first.body())
        assertEquals(placed.orderId, field(first, "orderId"))
        assertEquals(paymentId, field(first, "paymentId"))
        assertEquals("KRW", field(first, "currency"))
        assertTrue(first.body().contains("\"amount\":12000"), first.body())
        assertEquals(first.body(), again.body())
        assertEquals("PAYMENT_PROCESSING", status(placed))
    }

    @Test
    @DisplayName("다른 결제가 진행 중인 주문의 admission은 409 ORDER-012다")
    fun rejectsSecondPayment() {
        val placed = place("pay-admit-2")
        admit(placed, newPaymentId())

        assertProblem(admit(placed, newPaymentId()), 409, "ORDER-012")
    }

    @Test
    @DisplayName("취소된 앞 결제(replaces)의 몫으로 잡혀 있는 주문은 새 결제로 바꿔 잡는다. 늦게 온 앞 결제의 CANCELED는 주문을 바꾸지 않는다")
    fun replacesCanceledPayment() {
        val placed = place("pay-replace-1")
        val canceled = newPaymentId()
        val next = newPaymentId()
        admit(placed, canceled)

        val replaced = admit(placed, next, replaces = listOf(canceled))
        val again = admit(placed, next, replaces = listOf(canceled))

        assertEquals(200, replaced.statusCode(), replaced.body())
        assertEquals(next, field(replaced, "paymentId"))
        assertEquals(replaced.body(), again.body())
        assertEquals("PAYMENT_PROCESSING", status(placed))
        assertEquals(next, heldBy(placed))

        // 앞 결제의 CANCELED가 뒤늦게 온다. 그대로 두고 넘기지도 않는다.
        publishResult(placed, canceled, "CANCELED")
        awaitConsumed()
        assertEquals("PAYMENT_PROCESSING", status(placed))
        assertEquals(next, heldBy(placed))
        assertEquals(emptyList<String>(), TestKafka.read("$TOPIC.dlt").filter { it.key() == placed.orderId }.map { it.value() })

        publishResult(placed, next, "PAID")
        assertEquals("PAID", awaitStatus(placed, "PAID"))
    }

    @Test
    @DisplayName("주문을 잡은 결제가 replaces의 맨 앞이 아니어도 목록에 있으면 바꿔 잡는다 (#517)")
    fun replacesAnyCanceledPaymentInTheList() {
        val placed = place("pay-replace-6")
        // A가 주문을 잡은 채 취소됐고 그 CANCELED가 늦는다. B는 order에 닿기 전에 끊겨 취소됐다. C가 둘을 대신한다.
        val a = newPaymentId()
        val b = newPaymentId()
        val c = newPaymentId()
        admit(placed, a)

        // 가장 최근에 취소된 것(B)만 보내면 주문을 잡은 A와 엇갈려 거절된다.
        assertProblem(admit(placed, c, replaces = listOf(b)), 409, "ORDER-012")

        val replaced = admit(placed, c, replaces = listOf(b, a))
        assertEquals(200, replaced.statusCode(), replaced.body())
        assertEquals(c, heldBy(placed))

        // 뒤늦게 온 A, B의 CANCELED는 주문을 바꾸지 않는다.
        publishResult(placed, a, "CANCELED")
        publishResult(placed, b, "CANCELED")
        awaitConsumed()
        assertEquals("PAYMENT_PROCESSING", status(placed))
        assertEquals(c, heldBy(placed))
    }

    @Test
    @DisplayName("replaces가 아주 많아도 주문을 잡은 결제가 그 안에 있으면 바꿔 잡는다")
    fun replacesWithManyCanceledPayments() {
        val placed = place("pay-replace-7")
        val held = newPaymentId()
        val next = newPaymentId()
        admit(placed, held)

        val replaced = admit(placed, next, replaces = (1..1500).map { newPaymentId() } + held)

        assertEquals(200, replaced.statusCode(), replaced.body())
        assertEquals(next, heldBy(placed))
    }

    @Test
    @DisplayName("replaces가 지금 주문을 잡은 결제가 아니면 바꿔 잡지 않고 409 ORDER-012다. 늦게 닿은 옛 admission도 그렇다")
    fun keepsPaymentWhenReplacesDoesNotMatch() {
        val placed = place("pay-replace-2")
        val first = newPaymentId()
        val second = newPaymentId()
        admit(placed, first)

        assertProblem(admit(placed, newPaymentId(), replaces = listOf(newPaymentId())), 409, "ORDER-012")
        assertEquals(first, heldBy(placed))

        admit(placed, second, replaces = listOf(first))
        // first의 admission이 뒤늦게 다시 닿는다. first가 대신하는 결제는 없었다.
        assertProblem(admit(placed, first), 409, "ORDER-012")
        // 남의 주문은 replaces가 맞아도 없는 주문이다.
        assertProblem(admit(placed.copy(buyerId = newBuyer()), newPaymentId(), replaces = listOf(second)), 404, "ORDER-010")
        assertEquals(second, heldBy(placed))
    }

    @Test
    @DisplayName("결제 대기 중인 주문은 replaces가 있어도 그 결제의 몫으로 잡는다")
    fun admitsPendingOrderWithReplaces() {
        val placed = place("pay-replace-3")
        val paymentId = newPaymentId()

        val admitted = admit(placed, paymentId, replaces = listOf(newPaymentId()))

        assertEquals(200, admitted.statusCode(), admitted.body())
        assertEquals(paymentId, heldBy(placed))
    }

    @Test
    @DisplayName("결제 가능 시간이 지난 주문은 바꿔 잡지 않고 409 ORDER-011이다. 앞 결제의 CANCELED가 오면 PENDING으로 돌아간다")
    fun doesNotReplaceOnExpiredOrder() {
        val placed = place("pay-replace-4")
        val canceled = newPaymentId()
        admit(placed, canceled)
        expire(placed)

        assertProblem(admit(placed, newPaymentId(), replaces = listOf(canceled)), 409, "ORDER-011")
        assertEquals(canceled, heldBy(placed))

        publishResult(placed, canceled, "CANCELED")
        assertEquals("PENDING", awaitStatus(placed, "PENDING"))
    }

    @Test
    @DisplayName("같은 결제를 대신하는 admission이 동시에 와도 하나만 통과한다")
    fun replacesOnceOfConcurrentPayments() {
        val placed = place("pay-replace-5")
        val canceled = newPaymentId()
        admit(placed, canceled)
        val executor = Executors.newFixedThreadPool(6)

        val statuses = try {
            executor.invokeAll((1..6).map { Callable { admit(placed, newPaymentId(), replaces = listOf(canceled)).statusCode() } }).map { it.get() }
        } finally {
            executor.shutdown()
        }

        assertEquals(1, statuses.count { it == 200 }, statuses.toString())
        assertEquals(5, statuses.count { it == 409 }, statuses.toString())
    }

    @Test
    @DisplayName("다른 결제의 admission이 동시에 와도 하나만 통과한다")
    fun admitsOneOfConcurrentPayments() {
        val placed = place("pay-admit-3")
        val executor = Executors.newFixedThreadPool(6)

        val statuses = try {
            executor.invokeAll((1..6).map { Callable { admit(placed, newPaymentId()).statusCode() } }).map { it.get() }
        } finally {
            executor.shutdown()
        }

        assertEquals(1, statuses.count { it == 200 }, statuses.toString())
        assertEquals(5, statuses.count { it == 409 }, statuses.toString())
    }

    @Test
    @DisplayName("없는 주문, 남의 주문, 형식이 틀린 주문 id의 admission은 404 ORDER-010이다")
    fun hidesOtherOrdersFromAdmission() {
        val placed = place("pay-admit-4")

        assertProblem(admit(placed.copy(buyerId = newBuyer()), newPaymentId()), 404, "ORDER-010")
        assertProblem(admit(placed.copy(orderId = "ord_" + "0".repeat(32)), newPaymentId()), 404, "ORDER-010")
        assertProblem(admit(placed.copy(orderId = "not-an-id"), newPaymentId()), 404, "ORDER-010")
        assertEquals("PENDING", status(placed))
    }

    @Test
    @DisplayName("결제 가능 시간이 지난 주문의 admission은 409 ORDER-011이고 상태를 바꾸지 않는다")
    fun rejectsExpiredOrder() {
        val placed = place("pay-admit-5")
        expire(placed)

        assertProblem(admit(placed, newPaymentId()), 409, "ORDER-011")
        assertEquals("PENDING", status(placed))
    }

    @Test
    @DisplayName("PAID 결과를 받으면 주문을 PAID로 끝낸다. 다시 받아도 그대로고, 다른 결과는 넘기고, 새 admission은 409다")
    fun appliesPaid() {
        val placed = place("pay-result-1")
        val paymentId = newPaymentId()
        admit(placed, paymentId)

        publishResult(placed, paymentId, "PAID")
        publishResult(placed, paymentId, "PAID")

        assertEquals("PAID", awaitStatus(placed, "PAID"))
        publishResult(placed, paymentId, "FAILED")
        publishResult(placed, paymentId, "CANCELED")
        awaitConsumed()
        assertEquals("PAID", status(placed))
        assertProblem(admit(placed, paymentId), 409, "ORDER-012")
    }

    @Test
    @DisplayName("주문이 PAID가 되면 order.order-paid에 구매자와 상품을 실어 발행한다. key는 주문 id다")
    fun publishesOrderPaid() {
        // 제목에 따옴표와 역슬래시가 있어도 본문은 올바른 JSON이다. 가짜 catalog에는 JSON으로 적은 글자를 준다.
        val placed = place("paid-event-1", title = """우주 \"달리기\" \\ 1""")
        val paymentId = newPaymentId()
        admit(placed, paymentId)
        val before = Instant.now()

        publishResult(placed, paymentId, "PAID")

        val record = awaitOrderPaid(placed) ?: fail("order.order-paid가 발행되지 않았다")
        val body = jsonMapper.readTree(record.value())
        assertEquals(listOf("orderId", "buyerId", "productCode", "title", "contentVersion", "paidAt"), body.propertyNames().toList())
        assertEquals(placed.orderId, body.get("orderId").asString())
        assertEquals(placed.buyerId, body.get("buyerId").asString())
        assertEquals("paid-event-1", body.get("productCode").asString())
        assertEquals("""우주 "달리기" \ 1""", body.get("title").asString())
        assertEquals(3, body.get("contentVersion").asLong())
        val paidAt = Instant.parse(body.get("paidAt").asString())
        assertTrue(!paidAt.isBefore(before.minusSeconds(1)) && !paidAt.isAfter(Instant.now()), "paidAt=$paidAt")
        assertEquals(paidAt, paidAt(placed))
        val row = outboxStore.findByKey(placed.orderId).single()
        assertEquals("ORDER_PAID", row.type)
        assertEquals(record.value(), row.payload)
        assertEquals(row.id, String(record.headers().lastHeader("event-id").value()))
    }

    @Test
    @DisplayName("같은 PAID 결과를 다시 받아도 order.order-paid는 한 번만 발행한다")
    fun publishesOrderPaidOnce() {
        val placed = place("paid-event-2")
        val paymentId = newPaymentId()
        admit(placed, paymentId)

        publishResult(placed, paymentId, "PAID")
        publishResult(placed, paymentId, "PAID")
        awaitConsumed()

        assertEquals(1, outboxStore.findByKey(placed.orderId).size)
    }

    @Test
    @DisplayName("FAILED, CANCELED 결과와 넘긴 PAID 결과는 order.order-paid를 발행하지 않는다")
    fun publishesNothingUnlessPaid() {
        val failed = place("paid-event-3")
        val canceled = place("paid-event-4")
        val notHeld = place("paid-event-5")
        val failedPayment = newPaymentId()
        val canceledPayment = newPaymentId()
        admit(failed, failedPayment)
        admit(canceled, canceledPayment)
        admit(notHeld, newPaymentId())

        publishResult(failed, failedPayment, "FAILED")
        publishResult(canceled, canceledPayment, "CANCELED")
        // 주문을 잡지 않은 결제의 PAID는 넘긴다. 주문은 PAID가 되지 않는다.
        publishResult(notHeld, newPaymentId(), "PAID")
        awaitConsumed()

        assertEquals("FAILED", status(failed))
        assertEquals("PENDING", status(canceled))
        assertEquals("PAYMENT_PROCESSING", status(notHeld))
        listOf(failed, canceled, notHeld).forEach { assertTrue(outboxStore.findByKey(it.orderId).isEmpty(), it.orderId) }
        assertNull(paidAt(failed))
    }

    @Test
    @DisplayName("FAILED 결과를 받으면 주문을 FAILED로 끝낸다")
    fun appliesFailed() {
        val placed = place("pay-result-2")
        val paymentId = newPaymentId()
        admit(placed, paymentId)

        publishResult(placed, paymentId, "FAILED")
        publishResult(placed, paymentId, "FAILED")

        assertEquals("FAILED", awaitStatus(placed, "FAILED"))
        awaitConsumed()
        assertEquals("FAILED", status(placed))
        assertProblem(admit(placed, newPaymentId()), 409, "ORDER-012")
    }

    @Test
    @DisplayName("CANCELED 결과를 받으면 주문을 PENDING으로 되돌린다. 그 뒤 다른 결제로 다시 admission을 받을 수 있다")
    fun reopensCanceled() {
        val placed = place("pay-result-3")
        val paymentId = newPaymentId()
        admit(placed, paymentId)

        publishResult(placed, paymentId, "CANCELED")
        publishResult(placed, paymentId, "CANCELED")

        assertEquals("PENDING", awaitStatus(placed, "PENDING"))
        awaitConsumed()
        // 두 번째 CANCELED는 그대로 두는 것이지 넘기는 것이 아니다. dead letter topic에 남지 않는다.
        assertEquals(emptyList<String>(), TestKafka.read("$TOPIC.dlt").filter { it.key() == placed.orderId }.map { it.value() })
        assertEquals(200, admit(placed, newPaymentId()).statusCode())
        assertEquals("PAYMENT_PROCESSING", status(placed))
    }

    @Test
    @DisplayName("없는 주문의 CANCELED는 되돌릴 것이 없어 그대로 끝낸다. 없는 주문의 PAID, FAILED는 넘겨서 dead letter topic에 남긴다")
    fun ignoresCanceledOfMissingOrder() {
        val missing = place("pay-result-11").copy(orderId = "ord_" + UUID.randomUUID().toString().replace("-", ""))

        publishResult(missing, newPaymentId(), "CANCELED")
        publishResult(missing, newPaymentId(), "PAID")
        publishResult(missing, newPaymentId(), "FAILED")
        awaitConsumed()

        val dead = TestKafka.read("$TOPIC.dlt").filter { it.key() == missing.orderId }.map { it.value() }
        assertEquals(2, dead.size, dead.toString())
        assertTrue(dead.any { it.contains("\"PAID\"") } && dead.any { it.contains("\"FAILED\"") }, dead.toString())
    }

    @Test
    @DisplayName("그 주문을 잡고 있지 않은 결제의 CANCELED는 주문을 바꾸지 않는다. 결제 대기 중인 주문과 다른 결제가 진행 중인 주문이다")
    fun ignoresCanceledOfOtherPayment() {
        val pending = place("pay-result-9")
        val processing = place("pay-result-10")
        val heldBy = newPaymentId()
        admit(processing, heldBy)

        publishResult(pending, newPaymentId(), "CANCELED")
        publishResult(processing, newPaymentId(), "CANCELED")
        publishResult(pending.copy(orderId = "ord_" + "0".repeat(32)), newPaymentId(), "CANCELED")
        awaitConsumed()

        assertEquals("PENDING", status(pending))
        assertEquals("PAYMENT_PROCESSING", status(processing))
        publishResult(processing, heldBy, "PAID")
        assertEquals("PAID", awaitStatus(processing, "PAID"))
    }

    @Test
    @DisplayName("받아들일 수 없는 결과는 넘긴다. admission을 받지 않은 결제, 다른 결제, 없는 주문, 규칙에 맞지 않는 입력, 읽을 수 없는 본문이다. 뒤의 결과는 계속 처리한다")
    fun skipsUnacceptableResults() {
        val pending = place("pay-result-4")
        val processing = place("pay-result-5")
        val heldBy = newPaymentId()
        admit(processing, heldBy)

        publishResult(pending, newPaymentId(), "PAID")
        publishResult(processing, newPaymentId(), "PAID")
        publishResult(pending.copy(orderId = "ord_" + "0".repeat(32)), newPaymentId(), "PAID")
        publishResult(pending.copy(orderId = "not-an-id"), newPaymentId(), "PAID")
        publishResult(processing, heldBy, "paid")
        publishResult(processing, heldBy, "PENDING")
        TestKafka.publish(TOPIC, processing.orderId, """{"orderId":"${processing.orderId}","outcome":"PAID"}""")
        TestKafka.publish(TOPIC, processing.orderId, """{"orderId":"${processing.orderId}","paymentId":"$heldBy"}""")
        TestKafka.publish(TOPIC, processing.orderId, """{"paymentId":"$heldBy","outcome":"PAID"}""")
        TestKafka.publish(TOPIC, processing.orderId, "not json")
        TestKafka.publish(TOPIC, null, """{}""")
        awaitConsumed()

        assertEquals("PENDING", status(pending))
        assertEquals("PAYMENT_PROCESSING", status(processing))
        // 넘긴 결과는 dead letter topic에 본문과 key 그대로 남는다. 원래 위치와 이유가 header에 있다.
        val dead = TestKafka.read("$TOPIC.dlt").filter { it.key() == processing.orderId }
        assertEquals(7, dead.size, dead.map { it.value() }.toString())
        val unreadable = dead.single { it.value() == "not json" }
        assertEquals(TOPIC, String(unreadable.headers().lastHeader("kafka_dlt-original-topic").value()))
        assertNotNull(unreadable.headers().lastHeader("kafka_dlt-original-offset"))
        assertNotNull(unreadable.headers().lastHeader("kafka_dlt-exception-fqcn"))
        assertNull(unreadable.headers().lastHeader("kafka_dlt-exception-stacktrace"))
        // 넘긴 뒤에도 그 주문의 올바른 결과는 적용된다.
        publishResult(processing, heldBy, "PAID")
        assertEquals("PAID", awaitStatus(processing, "PAID"))
    }

    @Test
    @DisplayName("PAYMENT_PROCESSING인 주문은 구매자의 조회에 그 상태로 보인다")
    fun showsStatusToBuyer() {
        val placed = place("pay-result-6")
        admit(placed, newPaymentId())

        val response = order.get("/orders/${placed.orderId}", memberToken(placed.buyerId))

        assertEquals("PAYMENT_PROCESSING", field(response, "status"))
        assertTrue(!response.body().contains("pay_"), response.body())
    }

    @Test
    @DisplayName("입력이 규칙에 맞지 않으면 400 ORDER-013이다")
    fun rejectsInvalidInput() {
        val placed = place("pay-input-1")
        val paymentId = newPaymentId()
        val admission = "/internal/orders/${placed.orderId}/payment-admission"

        val invalid = listOf(
            admission to """{"buyerId":"${placed.buyerId}"}""",
            admission to """{"paymentId":"pay_1","buyerId":"${placed.buyerId}"}""",
            admission to """{"paymentId":"$paymentId"}""",
            admission to """{"paymentId":"$paymentId","buyerId":"someone"}""",
            admission to """{"paymentId":"$paymentId","buyerId":"${placed.buyerId}","replaces":["pay_1"]}""",
        )

        invalid.forEach { (path, body) -> assertProblem(order.post(path, body, payment), 400, "ORDER-013") }
        assertEquals("PENDING", status(placed))
    }

    @Test
    @DisplayName("결제용 내부 API는 payment만 호출한다. 토큰이 없으면 401, 계정과 다른 서비스는 403이다. 결제 결과를 받던 경로는 없어졌다")
    fun allowsOnlyPayment() {
        val placed = place("pay-auth-1")
        val paths = listOf(
            "/internal/orders/${placed.orderId}/payment-admission" to """{"paymentId":"${newPaymentId()}","buyerId":"${placed.buyerId}"}""",
        )

        paths.forEach { (path, body) ->
            assertProblem(order.post(path, body, token = null), 401, "ORDER-001")
            assertProblem(order.post(path, body, memberToken(placed.buyerId)), 403, "ORDER-002")
            assertProblem(order.post(path, body, InternalTokens.signService()), 403, "ORDER-002")
            // payment의 키로 서명했어도 발급자가 다르면 payment가 아니다.
            assertProblem(
                order.post(path, body, InternalTokens.signService(issuer = "store", kid = InternalTokens.PAYMENT_KID, key = InternalTokens.PAYMENT_KEY)),
                401,
                "ORDER-001",
            )
        }
        assertEquals("PENDING", status(placed))
        // 결제 결과는 Kafka로 받는다. HTTP 경로는 없어서 payment도 쓰지 못한다.
        assertProblem(
            order.post("/internal/orders/${placed.orderId}/payment-result", """{"paymentId":"${newPaymentId()}","outcome":"PAID"}""", payment),
            403,
            "ORDER-002",
        )
        // payment는 구매자의 경로를 쓰지 못한다.
        assertProblem(order.get("/orders", payment), 403, "ORDER-002")
    }

    private data class Placed(val orderId: String, val buyerId: String)

    private fun newBuyer(): String = "usr_" + UUID.randomUUID().toString().replace("-", "")

    private fun newPaymentId(): String = "pay_" + UUID.randomUUID().toString().replace("-", "")

    // 새 구매자로 주문을 만든다. title은 가짜 catalog의 응답(JSON)에 그대로 들어간다.
    private fun place(productCode: String, title: String = "$productCode 제목"): Placed {
        val buyerId = newBuyer()
        FakeCatalog.put(FakeCatalog.Product(productCode, title = title))
        val response = order.createOrder(productCode, token = memberToken(buyerId))
        assertEquals(201, response.statusCode(), response.body())
        return Placed(field(response, "id"), buyerId)
    }

    private fun admit(placed: Placed, paymentId: String, replaces: List<String> = emptyList()): HttpResponse<String> = order.post(
        "/internal/orders/${placed.orderId}/payment-admission",
        """{"paymentId":"$paymentId","buyerId":"${placed.buyerId}"${if (replaces.isEmpty()) "" else ""","replaces":[${replaces.joinToString(",") { "\"$it\"" }}]"""}}""",
        payment,
    )

    // 그 주문을 잡은 결제.
    private fun heldBy(placed: Placed): String? = dataSource.connection.use { connection ->
        connection.prepareStatement("select payment_id from orders where id = ?").use { statement ->
            statement.setString(1, placed.orderId)
            statement.executeQuery().use { rows ->
                rows.next()
                rows.getString(1)
            }
        }
    }

    // payment 대신 결제 결과를 발행한다. key는 주문 id다.
    private fun publishResult(placed: Placed, paymentId: String, outcome: String) = TestKafka.publish(
        TOPIC,
        placed.orderId,
        """{"orderId":"${placed.orderId}","paymentId":"$paymentId","outcome":"$outcome"}""",
    )

    // 주문이 그 상태가 될 때까지 기다린다(10초까지). 마지막에 읽은 상태를 돌려준다.
    private fun awaitStatus(placed: Placed, expected: String): String {
        val deadline = System.nanoTime() + 10_000_000_000
        while (status(placed) != expected && System.nanoTime() < deadline) {
            Thread.sleep(20)
        }
        return status(placed)
    }

    // 지금까지 발행한 결과를 order가 모두 읽을 때까지 기다린다.
    // 테스트 topic은 partition이 하나라 순서대로 읽는다. 맨 뒤에 새 주문의 결과를 하나 더 발행하고 그것이 적용되기를 기다린다.
    private fun awaitConsumed() {
        val marker = place("pay-marker-" + UUID.randomUUID())
        val paymentId = newPaymentId()
        admit(marker, paymentId)
        publishResult(marker, paymentId, "PAID")
        assertEquals("PAID", awaitStatus(marker, "PAID"))
    }

    private fun status(placed: Placed): String = dataSource.connection.use { connection ->
        connection.prepareStatement("select status from orders where id = ?").use { statement ->
            statement.setString(1, placed.orderId)
            statement.executeQuery().use { rows ->
                rows.next()
                rows.getString(1)
            }
        }
    }

    // 그 주문이 PAID가 된 시각. 없으면 null이다.
    private fun paidAt(placed: Placed): Instant? = dataSource.connection.use { connection ->
        connection.prepareStatement("select paid_at from orders where id = ?").use { statement ->
            statement.setString(1, placed.orderId)
            statement.executeQuery().use { rows ->
                rows.next()
                rows.getObject(1, java.time.LocalDateTime::class.java)?.toInstant(java.time.ZoneOffset.UTC)
            }
        }
    }

    // 그 주문의 order.order-paid가 topic에 들어올 때까지 기다린다(10초까지). 없으면 null이다.
    // 발행은 commit 뒤에 다른 thread가 한다. 그래서 주문이 PAID로 보인 직후에는 아직 없을 수 있다.
    private fun awaitOrderPaid(placed: Placed): org.apache.kafka.clients.consumer.ConsumerRecord<String, String>? {
        val deadline = System.nanoTime() + 10_000_000_000
        while (System.nanoTime() < deadline) {
            TestKafka.read(KafkaOutboxSender.ORDER_PAID_TOPIC).firstOrNull { it.key() == placed.orderId }?.let { return it }
            Thread.sleep(50)
        }
        return null
    }

    // 결제 가능 시간을 지난 시각으로 바꾼다.
    private fun expire(placed: Placed) {
        dataSource.connection.use { connection ->
            connection.prepareStatement("update orders set expires_at = utc_timestamp(6) - interval 1 second where id = ?").use { statement ->
                statement.setString(1, placed.orderId)
                statement.executeUpdate()
            }
        }
    }
}
