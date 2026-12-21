package com.esd.order.application

import com.esd.order.MySqlTestConfiguration
import com.esd.order.TestKafka
import com.esd.order.api.FakeCatalog
import com.esd.order.api.FakeCatalogConfiguration
import com.esd.order.api.InternalTokens
import com.esd.order.api.OrderClient
import com.esd.order.api.OrderClient.Companion.assertProblem
import com.esd.order.api.OrderClient.Companion.field
import com.esd.order.api.OrderClient.Companion.memberToken
import java.util.UUID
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

// 만료 처리 한 회차를 직접 호출한다. 주기 실행은 테스트 설정에서 꺼져 있다.
@Tag("db")
@Import(MySqlTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExpireOrdersTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val expireOrders: ExpireOrders,
    @param:Autowired private val dataSource: DataSource,
) {
    private val order = OrderClient(port)
    private val payment = InternalTokens.signPayment()

    @BeforeEach
    fun resetFakes() = FakeCatalog.reset()

    @Test
    @DisplayName("만료 시각이 지난 PENDING 주문만 EXPIRED로 바꾼다. 다시 실행하면 바꿀 것이 없다")
    fun expiresOverduePendingOrders() {
        val buyer = newBuyer()
        val overdue = place("expire-1", buyer)
        val fresh = place("expire-2", buyer)
        expire(overdue)

        val expired = expireOrders.execute()

        assertTrue(expired >= 1, "바꾼 수: $expired")
        assertEquals("EXPIRED", status(overdue))
        assertEquals("PENDING", status(fresh))
        assertEquals(0, expireOrders.execute())
        // 구매자의 조회에 그 상태로 보인다.
        assertEquals("EXPIRED", field(order.get("/orders/$overdue", memberToken(buyer)), "status"))
    }

    @Test
    @DisplayName("결제 중이거나 끝난 주문은 만료 시각이 지나도 바꾸지 않는다")
    fun keepsProcessingAndClosedOrders() {
        val buyer = newBuyer()
        val processing = place("expire-3", buyer)
        val paid = place("expire-4", buyer)
        val failed = place("expire-5", buyer)
        admit(processing, buyer, newPaymentId())
        close(paid, buyer, "PAID")
        close(failed, buyer, "FAILED")
        listOf(processing, paid, failed).forEach { expire(it) }

        expireOrders.execute()

        assertEquals("PAYMENT_PROCESSING", status(processing))
        assertEquals("PAID", status(paid))
        assertEquals("FAILED", status(failed))
    }

    @Test
    @DisplayName("결제가 취소돼 PENDING으로 돌아온 주문은 만료 시각이 지났으면 만료된다")
    fun expiresReopenedOrder() {
        val buyer = newBuyer()
        val reopened = place("expire-6", buyer)
        close(reopened, buyer, "CANCELED")
        expire(reopened)

        expireOrders.execute()

        assertEquals("EXPIRED", status(reopened))
    }

    @Test
    @DisplayName("EXPIRED 주문의 admission은 409 ORDER-011이다")
    fun rejectsAdmissionOfExpiredOrder() {
        val buyer = newBuyer()
        val overdue = place("expire-7", buyer)
        expire(overdue)
        expireOrders.execute()

        assertProblem(admit(overdue, buyer, newPaymentId()), 409, "ORDER-011")
        assertEquals("EXPIRED", status(overdue))
    }

    private fun newBuyer(): String = "usr_" + UUID.randomUUID().toString().replace("-", "")

    private fun newPaymentId(): String = "pay_" + UUID.randomUUID().toString().replace("-", "")

    private fun place(productCode: String, buyerId: String): String {
        FakeCatalog.put(FakeCatalog.Product(productCode))
        val response = order.createOrder(productCode, token = memberToken(buyerId))
        assertEquals(201, response.statusCode(), response.body())
        return field(response, "id")
    }

    private fun admit(orderId: String, buyerId: String, paymentId: String) =
        order.post("/internal/orders/$orderId/payment-admission", """{"paymentId":"$paymentId","buyerId":"$buyerId"}""", payment)

    // admission을 받고 결과를 적용한다.
    private fun close(orderId: String, buyerId: String, outcome: String) {
        val paymentId = newPaymentId()
        assertEquals(200, admit(orderId, buyerId, paymentId).statusCode())
        TestKafka.publish("payment.payment-result", orderId, """{"orderId":"$orderId","paymentId":"$paymentId","outcome":"$outcome"}""")
        // 결과는 Kafka로 받아서 적용이 조금 뒤에 된다. 적용될 때까지 기다린다.
        val expected = if (outcome == "CANCELED") "PENDING" else outcome
        val deadline = System.nanoTime() + 10_000_000_000
        while (status(orderId) != expected && System.nanoTime() < deadline) {
            Thread.sleep(20)
        }
        assertEquals(expected, status(orderId))
    }

    private fun status(orderId: String): String = dataSource.connection.use { connection ->
        connection.prepareStatement("select status from orders where id = ?").use { statement ->
            statement.setString(1, orderId)
            statement.executeQuery().use { rows ->
                rows.next()
                rows.getString(1)
            }
        }
    }

    // 결제 가능 시간을 지난 시각으로 바꾼다.
    private fun expire(orderId: String) {
        dataSource.connection.use { connection ->
            connection.prepareStatement("update orders set expires_at = utc_timestamp(6) - interval 1 second where id = ?").use { statement ->
                statement.setString(1, orderId)
                statement.executeUpdate()
            }
        }
    }
}
