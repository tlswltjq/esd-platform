package com.esd.e2e

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

// payment와 order를 실제로 띄워 결제의 끝 상태를 확인한다(#472).
// 결제의 확정(payment), Kafka 발행, 주문 반영(order)은 서로 다른 시점에 끝난다. 그래서 응답 직후가 아니라
// 제한 시간 안의 최종 상태를 본다(eventually).
class PaymentOrderTest {
    @Test
    @DisplayName("결제하면 결제와 주문이 모두 PAID가 되고, 같은 결과를 다시 받아도 차감과 order.order-paid는 한 건이다")
    fun paysOnce() {
        val buyer = Buyer()
        buyer.charge(10_000)
        val orderId = buyer.order()

        val paid = buyer.pay(orderId)

        assertThat(paid.status).isEqualTo(201)
        assertThat(paid.body["status"].asString()).isEqualTo("PAID")
        val paymentId = paid.body["id"].asString()
        eventually({ stateOf(buyer, orderId) }) {
            assertThat(buyer.orderStatus(orderId)).isEqualTo("PAID")
        }

        // 같은 결과를 다시 전달한다. 발행된 메시지를 topic에 그대로 한 번 더 넣고, 결제 요청도 다시 보낸다.
        val published = Kafka.read(Kafka.PAYMENT_RESULT).single { it.key() == orderId }
        Kafka.publish(Kafka.PAYMENT_RESULT, orderId, published.value())
        val again = buyer.pay(orderId, instance = 1)

        assertThat(again.status).isEqualTo(200)
        assertThat(again.body["id"].asString()).isEqualTo(paymentId)
        awaitOrderConsumed(buyer, orderId)
        assertThat(buyer.orderStatus(orderId)).isEqualTo("PAID")
        assertThat(buyer.paymentStatus(paymentId)).isEqualTo("PAID")
        assertThat(buyer.balance()).isEqualTo(10_000 - FakeCatalog.PRICE)
        assertThat(debits(buyer)).isEqualTo(1)
        assertThat(deadLetters(orderId)).isEmpty()
        // order는 주문이 PAID가 됐다고 한 번만 발행한다. 같은 결제 결과를 두 번 받았어도 그렇다.
        eventually({ stateOf(buyer, orderId) }) {
            val orderPaid = Kafka.read(Kafka.ORDER_PAID).filter { it.key() == orderId }
            assertThat(orderPaid).hasSize(1)
            assertThat(Buyer.MAPPER.readTree(orderPaid.single().value())["buyerId"].asString()).isEqualTo(buyer.accountId)
        }
    }

    @Test
    @DisplayName("잔액이 부족하면 차감 없이 결제가 취소되고 주문은 PENDING으로 돌아와 다시 결제할 수 있다")
    fun returnsToPendingWhenBalanceIsShort() {
        val buyer = Buyer()
        val orderId = buyer.order()

        val refused = buyer.pay(orderId)

        assertThat(refused.status).isEqualTo(409)
        assertThat(refused.body["code"].asString()).isEqualTo("PAYMENT-010")
        eventually({ stateOf(buyer, orderId) }) {
            assertThat(buyer.orderStatus(orderId)).isEqualTo("PENDING")
        }
        assertThat(paymentStatuses(orderId)).containsExactly("CANCELED")
        assertThat(debits(buyer)).isEqualTo(0)
        assertThat(buyer.balance()).isEqualTo(0)

        // 주문이 PENDING으로 돌아왔으므로 충전한 뒤 다시 결제할 수 있다. 새 결제가 만들어진다.
        buyer.charge(10_000)
        val paid = buyer.pay(orderId)

        assertThat(paid.status).isEqualTo(201)
        eventually({ stateOf(buyer, orderId) }) {
            assertThat(buyer.orderStatus(orderId)).isEqualTo("PAID")
        }
        assertThat(paymentStatuses(orderId)).containsExactly("CANCELED", "PAID")
        assertThat(debits(buyer)).isEqualTo(1)
        assertThat(buyer.balance()).isEqualTo(10_000 - FakeCatalog.PRICE)
    }

    @Test
    @DisplayName("잔액 부족으로 취소된 뒤 주문이 PENDING으로 돌아오기를 기다리지 않고 바로 다시 결제해도 결제된다")
    fun paysAgainWithoutWaitingForCancel() {
        val buyer = Buyer()
        // 취소의 반영과 재결제가 엇갈리는 때를 여러 번 만든다. 주문이 아직 앞 결제의 몫이면 order가 새 결제로 바꿔 잡는다(#493).
        val orderIds = (1..REPAID_ORDERS).map { buyer.order() }

        orderIds.forEach { orderId ->
            val refused = buyer.pay(orderId)
            assertThat(refused.status).isEqualTo(409)
            assertThat(refused.body["code"].asString()).isEqualTo("PAYMENT-010")

            buyer.charge(FakeCatalog.PRICE)
            val paid = buyer.pay(orderId, instance = 1)

            assertThat(paid.status).isEqualTo(201)
        }

        orderIds.forEach { orderId ->
            eventually({ stateOf(buyer, orderId) }) {
                assertThat(buyer.orderStatus(orderId)).isEqualTo("PAID")
            }
            awaitOrderConsumed(buyer, orderId)
            assertThat(buyer.orderStatus(orderId)).isEqualTo("PAID")
            assertThat(paymentStatuses(orderId)).containsExactly("CANCELED", "PAID")
            assertThat(outcomes(orderId)).containsExactly("CANCELED", "PAID")
            assertThat(deadLetters(orderId)).isEmpty()
        }
        assertThat(debits(buyer)).isEqualTo(REPAID_ORDERS.toLong())
        assertThat(buyer.balance()).isEqualTo(0)
    }

    @Test
    @DisplayName("order의 답을 못 받아 끊긴 결제는 차감 없이 취소되고, 주문은 PENDING으로 돌아온 뒤 기한이 지나면 EXPIRED가 된다")
    fun cancelsStalePayment() {
        val buyer = Buyer()
        buyer.charge(10_000)
        val orderId = buyer.order()
        Platform.orderProxy.fault(orderId, OrderProxy.Fault.LOSE_ANSWER)

        val failed = buyer.pay(orderId)

        // order는 주문을 결제의 몫으로 잡았고 payment는 그 답을 받지 못했다.
        assertThat(failed.status).isEqualTo(502)
        assertThat(buyer.orderStatus(orderId)).isEqualTo("PAYMENT_PROCESSING")
        assertThat(paymentStatuses(orderId)).containsExactly("PROCESSING")

        // 다시 요청하지 않아도 payment가 끊긴 결제를 취소하고(payment.stale.after), 그 결과로 주문이 풀린다.
        eventually({ stateOf(buyer, orderId) }) {
            assertThat(paymentStatuses(orderId)).containsExactly("CANCELED")
            assertThat(buyer.orderStatus(orderId)).isEqualTo("PENDING")
        }
        assertThat(debits(buyer)).isEqualTo(0)
        assertThat(buyer.balance()).isEqualTo(10_000)

        // 결제 가능 시간(30분)을 기다리는 대신 주문의 만료 시각을 과거로 옮긴다.
        Platform.orderDb.update("update orders set expires_at = utc_timestamp(6) - interval 1 second where id = ?", orderId)

        eventually({ stateOf(buyer, orderId) }) {
            assertThat(buyer.orderStatus(orderId)).isEqualTo("EXPIRED")
        }
        val expired = buyer.pay(orderId)
        assertThat(expired.status).isEqualTo(409)
        assertThat(debits(buyer)).isEqualTo(0)
        assertThat(buyer.balance()).isEqualTo(10_000)
    }

    @Test
    @DisplayName("처리 중인 결제는 기준 시간이 지나도 취소되지 않고 PAID로 끝난다")
    fun doesNotCancelPaymentInFlight() {
        val buyer = Buyer()
        buyer.charge(10_000)
        val orderId = buyer.order()
        // order의 답이 payment.stale.after보다 늦게 온다. 그동안 결제는 PROCESSING이고 만든 지 기준 시간이 지난다.
        Platform.orderProxy.fault(orderId, OrderProxy.Fault.SLOW_ANSWER)

        val paid = buyer.pay(orderId)

        assertThat(paid.status).isEqualTo(201)
        assertThat(paid.body["status"].asString()).isEqualTo("PAID")
        eventually({ stateOf(buyer, orderId) }) {
            assertThat(buyer.orderStatus(orderId)).isEqualTo("PAID")
        }
        awaitOrderConsumed(buyer, orderId)
        assertThat(paymentStatuses(orderId)).containsExactly("PAID")
        assertThat(outcomes(orderId)).containsExactly("PAID")
        assertThat(debits(buyer)).isEqualTo(1)
        assertThat(deadLetters(orderId)).isEmpty()
    }

    @Test
    @DisplayName("payment 인스턴스가 둘이어도 끊긴 결제는 한 번만 취소된다")
    fun cancelsStalePaymentOnce() {
        val buyer = Buyer()
        buyer.charge(100_000)
        val orderIds = (1..STALE_PAYMENTS).map { buyer.order() }
        orderIds.forEach { Platform.orderProxy.fault(it, OrderProxy.Fault.LOSE_ANSWER) }

        // 같은 때에 끊긴 결제를 여럿 만든다. 두 인스턴스의 취소 회차가 같은 결제들을 두고 겹친다.
        val pool = Executors.newFixedThreadPool(STALE_PAYMENTS)
        val answers = try {
            pool.invokeAll(orderIds.mapIndexed { index, orderId -> Callable { buyer.pay(orderId, instance = index % 2) } }).map { it.get() }
        } finally {
            pool.shutdown()
        }
        assertThat(answers.map { it.status }).containsOnly(502)

        orderIds.forEach { orderId ->
            eventually({ stateOf(buyer, orderId) }) {
                assertThat(paymentStatuses(orderId)).containsExactly("CANCELED")
                assertThat(buyer.orderStatus(orderId)).isEqualTo("PENDING")
            }
        }
        // 취소 회차가 몇 번 더 돌 시간을 준 뒤에도 주문마다 취소 결과는 하나다. order가 topic을 끝까지 읽기를 기다리는 것으로 대신한다.
        orderIds.forEach { orderId ->
            awaitOrderConsumed(buyer, orderId)
            assertThat(outboxRows(orderId)).isEqualTo(1)
            assertThat(outcomes(orderId)).containsExactly("CANCELED")
            assertThat(deadLetters(orderId)).isEmpty()
        }
        assertThat(debits(buyer)).isEqualTo(0)
        assertThat(buyer.balance()).isEqualTo(100_000)
    }

    // order가 결제 결과 topic을 끝까지 읽을 때까지 기다린다.
    private fun awaitOrderConsumed(buyer: Buyer, orderId: String) {
        eventually({ stateOf(buyer, orderId) }) {
            assertThat(Kafka.consumedAll("order", Kafka.PAYMENT_RESULT)).isTrue()
        }
    }

    // 그 주문의 결제들의 상태. 만든 순서다.
    private fun paymentStatuses(orderId: String): List<String> =
        Platform.paymentDb.query("select status from payment where order_id = ? order by created_at", orderId).map { it["status"] as String }

    // 그 계정의 원장에 있는 결제 차감의 수.
    private fun debits(buyer: Buyer): Long =
        Platform.paymentDb.count("select count(*) from wallet_entry where account_id = ? and type = 'PAYMENT'", buyer.accountId)

    private fun outboxRows(orderId: String): Long = Platform.paymentDb.count("select count(*) from outbox where message_key = ?", orderId)

    // 그 주문으로 발행된 결제 결과들.
    private fun outcomes(orderId: String): List<String> =
        Kafka.read(Kafka.PAYMENT_RESULT).filter { it.key() == orderId }.map { Buyer.MAPPER.readTree(it.value())["outcome"].asString() }

    private fun deadLetters(orderId: String): List<String> =
        Kafka.read(Kafka.PAYMENT_RESULT_DLT).filter { it.key() == orderId }.map { it.value() }

    companion object {
        private const val STALE_PAYMENTS = 8
        private const val REPAID_ORDERS = 5
    }
}
