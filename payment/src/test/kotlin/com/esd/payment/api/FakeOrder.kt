package com.esd.payment.api

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar

// order 서비스 자리에 세우는 가짜 HTTP 서버. JDK의 HttpServer를 쓴다.
// 결제용 내부 API 둘(payment-admission, payment-result)에 실제 order와 같은 규칙과 모양으로 응답한다.
// 받은 요청을 모두 기록한다. 테스트 JVM에 하나만 뜬다.
object FakeOrder {
    class Order(
        val orderId: String,
        val buyerId: String,
        val amount: Long,
        // PENDING, PAYMENT_PROCESSING, PAID, FAILED, EXPIRED
        @Volatile var status: String = "PENDING",
        @Volatile var paymentId: String? = null,
        val currency: String = "KRW",
    )

    class Received(val path: String, val token: String?, val body: String)

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val orders = ConcurrentHashMap<String, Order>()
    val received = CopyOnWriteArrayList<Received>()

    // 0이 아니면 admission에 이 상태 코드로 응답한다.
    @Volatile
    var failAdmissionWith: Int = 0

    // 0이 아니면 result에 이 상태 코드로 응답한다.
    @Volatile
    var failResultWith: Int = 0

    val url: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
    }

    fun reset() {
        failAdmissionWith = 0
        failResultWith = 0
    }

    // 주문은 지우지 않는다. 테스트마다 새 id를 쓴다.
    fun put(buyerId: String, amount: Long, status: String = "PENDING", currency: String = "KRW"): Order {
        val order = Order("ord_" + UUID.randomUUID().toString().replace("-", ""), buyerId, amount, status, currency = currency)
        orders[order.orderId] = order
        return order
    }

    fun requestsFor(orderId: String, kind: String): List<Received> = received.filter { it.path == "/internal/orders/$orderId/$kind" }

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val body = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
        received.add(Received(path, exchange.requestHeaders.getFirst("X-Internal-Token"), body))
        val match = Regex("^/internal/orders/([^/]+)/(payment-admission|payment-result)$").find(path)
        if (match == null) {
            respond(exchange, 404, problem("ORDER-900"))
            return
        }
        val order = orders[match.groupValues[1]]
        val paymentId = text(body, "paymentId")
        if (match.groupValues[2] == "payment-admission") {
            admit(exchange, order, paymentId, text(body, "buyerId"))
        } else {
            result(exchange, order, paymentId, text(body, "outcome"))
        }
    }

    private fun admit(exchange: HttpExchange, order: Order?, paymentId: String, buyerId: String) {
        if (failAdmissionWith != 0) {
            respond(exchange, failAdmissionWith, problem("ORDER-999"))
            return
        }
        if (order == null || order.buyerId != buyerId) {
            respond(exchange, 404, problem("ORDER-010"))
            return
        }
        synchronized(order) {
            when {
                order.status == "PENDING" -> {
                    order.status = "PAYMENT_PROCESSING"
                    order.paymentId = paymentId
                }
                order.status == "PAYMENT_PROCESSING" && order.paymentId == paymentId -> Unit
                order.status == "EXPIRED" -> {
                    respond(exchange, 409, problem("ORDER-011"))
                    return
                }
                else -> {
                    respond(exchange, 409, problem("ORDER-012"))
                    return
                }
            }
        }
        respond(
            exchange,
            200,
            """{"orderId":"${order.orderId}","paymentId":"$paymentId","amount":${order.amount},"currency":"${order.currency}",""" +
                """"expiresAt":"2099-01-01T00:00:00Z"}""",
        )
    }

    private fun result(exchange: HttpExchange, order: Order?, paymentId: String, outcome: String) {
        if (failResultWith != 0) {
            respond(exchange, failResultWith, problem("ORDER-999"))
            return
        }
        if (order == null) {
            respond(exchange, 404, problem("ORDER-010"))
            return
        }
        synchronized(order) {
            val held = order.status == "PAYMENT_PROCESSING" && order.paymentId == paymentId
            when {
                outcome == "PAID" && held -> order.status = "PAID"
                outcome == "PAID" && order.status == "PAID" && order.paymentId == paymentId -> Unit
                outcome == "CANCELED" && held -> {
                    order.status = "PENDING"
                    order.paymentId = null
                }
                outcome == "CANCELED" && order.status == "PENDING" && order.paymentId == null -> Unit
                else -> {
                    respond(exchange, 409, problem("ORDER-012"))
                    return
                }
            }
        }
        respond(exchange, 200, """{"orderId":"${order.orderId}","status":"${order.status}"}""")
    }

    private fun text(body: String, name: String): String = Regex(""""$name":"([^"]*)"""").find(body)?.groupValues?.get(1) ?: ""

    private fun problem(code: String): String = """{"type":"about:blank","title":"x","status":0,"code":"$code"}"""

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        try {
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        } catch (e: Exception) {
            // payment가 먼저 끊은 경우. 무시한다.
        } finally {
            exchange.close()
        }
    }
}

// 이 설정을 가져온 테스트는 payment가 가짜 order를 호출한다. 가져오지 않은 테스트는 아무도 듣지 않는 주소를 호출한다.
@TestConfiguration(proxyBeanMethods = false)
class FakeOrderConfiguration {
    @Bean
    fun fakeOrderUrl(): DynamicPropertyRegistrar = DynamicPropertyRegistrar { registry ->
        registry.add("order.url") { FakeOrder.url }
    }
}
