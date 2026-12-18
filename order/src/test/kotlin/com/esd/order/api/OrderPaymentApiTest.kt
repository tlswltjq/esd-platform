package com.esd.order.api

import com.esd.order.PostgresTestConfiguration
import com.esd.order.api.OrderClient.Companion.assertProblem
import com.esd.order.api.OrderClient.Companion.field
import com.esd.order.api.OrderClient.Companion.memberToken
import java.net.http.HttpResponse
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.sql.DataSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// payment가 호출하는 결제용 내부 API. 테스트가 payment의 키로 서명한 서비스 토큰을 싣는다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderPaymentApiTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val dataSource: DataSource,
) {
    private val order = OrderClient(port)
    private val payment = InternalTokens.signPayment()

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
    @DisplayName("PAID 결과는 주문을 PAID로 끝낸다. 다시 받으면 같은 응답이고, 다른 결과와 새 admission은 409다")
    fun appliesPaid() {
        val placed = place("pay-result-1")
        val paymentId = newPaymentId()
        admit(placed, paymentId)

        val first = result(placed, paymentId, "PAID")
        val again = result(placed, paymentId, "PAID")

        assertEquals(200, first.statusCode(), first.body())
        assertEquals("PAID", field(first, "status"))
        assertEquals(first.body(), again.body())
        assertEquals("PAID", status(placed))
        assertProblem(result(placed, paymentId, "FAILED"), 409, "ORDER-012")
        assertProblem(result(placed, paymentId, "CANCELED"), 409, "ORDER-012")
        assertProblem(admit(placed, paymentId), 409, "ORDER-012")
        assertEquals("PAID", status(placed))
    }

    @Test
    @DisplayName("FAILED 결과는 주문을 FAILED로 끝낸다")
    fun appliesFailed() {
        val placed = place("pay-result-2")
        val paymentId = newPaymentId()
        admit(placed, paymentId)

        val response = result(placed, paymentId, "FAILED")

        assertEquals("FAILED", field(response, "status"))
        assertEquals(response.body(), result(placed, paymentId, "FAILED").body())
        assertProblem(admit(placed, newPaymentId()), 409, "ORDER-012")
    }

    @Test
    @DisplayName("CANCELED 결과는 주문을 PENDING으로 되돌린다. 그 뒤 다른 결제로 다시 admission을 받을 수 있다")
    fun reopensCanceled() {
        val placed = place("pay-result-3")
        val paymentId = newPaymentId()
        admit(placed, paymentId)

        val first = result(placed, paymentId, "CANCELED")
        val again = result(placed, paymentId, "CANCELED")

        assertEquals("PENDING", field(first, "status"))
        assertEquals(first.body(), again.body())
        assertEquals(200, admit(placed, newPaymentId()).statusCode())
        assertEquals("PAYMENT_PROCESSING", status(placed))
    }

    @Test
    @DisplayName("admission을 받지 않은 결제나 다른 결제의 결과는 409 ORDER-012이고, 없는 주문은 404다")
    fun rejectsResultWithoutAdmission() {
        val pending = place("pay-result-4")
        val processing = place("pay-result-5")
        admit(processing, newPaymentId())

        assertProblem(result(pending, newPaymentId(), "PAID"), 409, "ORDER-012")
        assertProblem(result(processing, newPaymentId(), "PAID"), 409, "ORDER-012")
        assertProblem(result(pending.copy(orderId = "ord_" + "0".repeat(32)), newPaymentId(), "PAID"), 404, "ORDER-010")
        assertEquals("PENDING", status(pending))
        assertEquals("PAYMENT_PROCESSING", status(processing))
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
        val result = "/internal/orders/${placed.orderId}/payment-result"

        val invalid = listOf(
            admission to """{"buyerId":"${placed.buyerId}"}""",
            admission to """{"paymentId":"pay_1","buyerId":"${placed.buyerId}"}""",
            admission to """{"paymentId":"$paymentId"}""",
            admission to """{"paymentId":"$paymentId","buyerId":"someone"}""",
            result to """{"outcome":"PAID"}""",
            result to """{"paymentId":"$paymentId"}""",
            result to """{"paymentId":"$paymentId","outcome":"paid"}""",
            result to """{"paymentId":"$paymentId","outcome":"PENDING"}""",
        )

        invalid.forEach { (path, body) -> assertProblem(order.post(path, body, payment), 400, "ORDER-013") }
        assertEquals("PENDING", status(placed))
    }

    @Test
    @DisplayName("결제용 내부 API는 payment만 호출한다. 토큰이 없으면 401, 계정과 다른 서비스는 403이다")
    fun allowsOnlyPayment() {
        val placed = place("pay-auth-1")
        val paths = listOf(
            "/internal/orders/${placed.orderId}/payment-admission" to """{"paymentId":"${newPaymentId()}","buyerId":"${placed.buyerId}"}""",
            "/internal/orders/${placed.orderId}/payment-result" to """{"paymentId":"${newPaymentId()}","outcome":"PAID"}""",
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
        // payment는 구매자의 경로를 쓰지 못한다.
        assertProblem(order.get("/orders", payment), 403, "ORDER-002")
    }

    private data class Placed(val orderId: String, val buyerId: String)

    private fun newBuyer(): String = "usr_" + UUID.randomUUID().toString().replace("-", "")

    private fun newPaymentId(): String = "pay_" + UUID.randomUUID().toString().replace("-", "")

    // 새 구매자로 주문을 만든다.
    private fun place(productCode: String): Placed {
        val buyerId = newBuyer()
        FakeCatalog.put(FakeCatalog.Product(productCode))
        val response = order.createOrder(productCode, token = memberToken(buyerId))
        assertEquals(201, response.statusCode(), response.body())
        return Placed(field(response, "id"), buyerId)
    }

    private fun admit(placed: Placed, paymentId: String): HttpResponse<String> = order.post(
        "/internal/orders/${placed.orderId}/payment-admission",
        """{"paymentId":"$paymentId","buyerId":"${placed.buyerId}"}""",
        payment,
    )

    private fun result(placed: Placed, paymentId: String, outcome: String): HttpResponse<String> = order.post(
        "/internal/orders/${placed.orderId}/payment-result",
        """{"paymentId":"$paymentId","outcome":"$outcome"}""",
        payment,
    )

    private fun status(placed: Placed): String = dataSource.connection.use { connection ->
        connection.prepareStatement("select status from orders where id = ?").use { statement ->
            statement.setString(1, placed.orderId)
            statement.executeQuery().use { rows ->
                rows.next()
                rows.getString(1)
            }
        }
    }

    // 결제 가능 시간을 지난 시각으로 바꾼다.
    private fun expire(placed: Placed) {
        dataSource.connection.use { connection ->
            connection.prepareStatement("update orders set expires_at = now() - interval '1 second' where id = ?").use { statement ->
                statement.setString(1, placed.orderId)
                statement.executeUpdate()
            }
        }
    }
}
