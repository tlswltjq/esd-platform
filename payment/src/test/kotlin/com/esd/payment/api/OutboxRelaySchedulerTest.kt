package com.esd.payment.api

import com.esd.outbox.OutboxMetrics
import com.esd.payment.PostgresTestConfiguration
import com.esd.payment.api.PaymentClient.Companion.memberToken
import com.esd.payment.api.PaymentClient.Companion.newBuyer
import io.micrometer.core.instrument.MeterRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import
import org.springframework.test.annotation.DirtiesContext

// relay의 주기 실행을 켠 서버를 띄운다. 다른 테스트의 전달을 가로채지 않게 이 클래스가 끝나면 컨텍스트를 닫는다.
@Tag("db")
@DirtiesContext
@Import(PostgresTestConfiguration::class, FakeOrderConfiguration::class)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["esd.outbox.enabled=true", "esd.outbox.interval=200ms"],
)
class OutboxRelaySchedulerTest(
    @param:LocalServerPort private val port: Int,
    @param:Autowired private val meterRegistry: MeterRegistry,
) {
    private val payment = PaymentClient(port)

    @Test
    @DisplayName("결과 발행에 실패한 결제를 구매자가 다시 요청하지 않아도 scheduler가 전달해 주문이 PAID가 된다")
    fun deliversOnSchedule() {
        val buyerId = newBuyer()
        val buyer = memberToken(buyerId)
        FakeOrder.reset()
        payment.charge(20000, token = buyer)
        val order = FakeOrder.put(buyerId, 12000)
        FakeOrder.failResultWith = 500
        assertEquals(201, payment.pay(order.orderId, buyer).statusCode())
        assertEquals("PAYMENT_PROCESSING", order.status)
        // 발행되지 않은 결과가 지표에 보인다.
        assertTrue(meterRegistry.get(OutboxMetrics.PENDING).gauge().value() >= 1.0)
        assertTrue(meterRegistry.get(OutboxMetrics.OLDEST_AGE).gauge().value() > 0.0)

        FakeOrder.failResultWith = 0
        val deadline = System.currentTimeMillis() + 10000
        while (System.currentTimeMillis() < deadline && order.status != "PAID") {
            Thread.sleep(100)
        }

        assertEquals("PAID", order.status)
    }
}
