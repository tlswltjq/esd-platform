package com.esd.e2e

import java.time.Duration

// 두 서비스의 최종 상태를 기다린다. 정해 둔 시간만큼 쉬지 않고, 제한 시간 안에서 짧게 반복해 확인한다.
// 확인이 통과하면 바로 끝난다. 제한 시간이 지나면 마지막 실패에 양쪽 서비스의 상태(state)를 붙여 실패한다.
fun eventually(state: () -> String, timeout: Duration = Duration.ofSeconds(30), check: () -> Unit) {
    val deadline = System.nanoTime() + timeout.toNanos()
    while (true) {
        try {
            check()
            return
        } catch (e: AssertionError) {
            if (System.nanoTime() >= deadline) {
                throw AssertionError("${timeout.seconds}초 안에 기대한 상태가 되지 않았다.\n${e.message}\n${state()}", e)
            }
        }
        Thread.sleep(100)
    }
}

// 한 주문에 대해 두 서비스가 가진 것을 모두 적는다. 실패했을 때 어느 쪽이 어긋났는지 보려고 쓴다.
fun stateOf(buyer: Buyer, orderId: String): String = buildString {
    appendLine("--- order ---")
    Platform.orderDb.query("select id, status, payment_id, expires_at from orders where id = ?", orderId).forEach { appendLine(it) }
    appendLine("--- payment ---")
    Platform.paymentDb.query("select id, status, amount, created_at, paid_at from payment where order_id = ? order by created_at", orderId)
        .forEach { appendLine(it) }
    appendLine("--- payment.outbox ---")
    Platform.paymentDb.query("select seq, payload, attempts, published_at from outbox where message_key = ? order by seq", orderId).forEach { appendLine(it) }
    appendLine("--- payment.wallet ---")
    Platform.paymentDb.query("select balance from wallet where account_id = ?", buyer.accountId).forEach { appendLine(it) }
    Platform.paymentDb.query("select type, amount, balance_after, payment_id from wallet_entry where account_id = ? order by created_at", buyer.accountId)
        .forEach { appendLine(it) }
    appendLine("--- topic ${Kafka.PAYMENT_RESULT} ---")
    Kafka.read(Kafka.PAYMENT_RESULT).filter { it.key() == orderId }.forEach { appendLine(it.value()) }
    appendLine("--- topic ${Kafka.PAYMENT_RESULT_DLT} ---")
    Kafka.read(Kafka.PAYMENT_RESULT_DLT).filter { it.key() == orderId }.forEach { appendLine(it.value()) }
}
