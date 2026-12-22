package com.esd.payment.api

import com.esd.payment.TestKafka
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.serialization.StringDeserializer
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar

// order 서비스 자리에 세우는 가짜다. 테스트 JVM에 하나만 뜬다.
//   admission: JDK의 HttpServer로 받는다. 실제 order와 같은 규칙과 모양으로 응답한다.
//   결제 결과: Kafka topic payment.payment-result를 읽어 주문에 적용한다. 받아들일 수 없는 결과는 실제 order처럼 넘긴다.
// 받은 요청과 결과를 모두 기록한다. 결과는 path를 ".../payment-result"로 적는다(토큰은 없다).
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

    // 0이 아니면 결제 결과의 발행이 실패한다(TestOutboxSender). broker에 닿지 못하는 상황이다. 값은 0인지만 본다.
    @Volatile
    var failResultWith: Int = 0

    val url: String get() = "http://127.0.0.1:${server.address.port}"

    // 읽은 결제 결과의 event-id(outbox 행 id).
    private val consumed = ConcurrentHashMap.newKeySet<String>()

    init {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
        Thread(::consumeResults, "fake-order-consumer").apply { isDaemon = true }.start()
    }

    // 그 event-id의 결과를 읽을 때까지 기다린다(10초까지).
    fun awaitConsumed(eventId: String) {
        val deadline = System.nanoTime() + 10_000_000_000
        while (eventId !in consumed && System.nanoTime() < deadline) {
            Thread.sleep(5)
        }
    }

    private fun consumeResults() {
        val props = mapOf<String, Any>(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to TestKafka.bootstrapServers,
            ConsumerConfig.GROUP_ID_CONFIG to "fake-order",
            ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
        )
        KafkaConsumer(props, StringDeserializer(), StringDeserializer()).use { consumer ->
            consumer.subscribe(listOf("payment.payment-result"))
            while (true) {
                consumer.poll(Duration.ofMillis(100)).forEach { record ->
                    val body = record.value()
                    val orderId = text(body, "orderId")
                    received.add(Received("/internal/orders/$orderId/payment-result", null, body))
                    apply(orders[orderId], text(body, "paymentId"), text(body, "outcome"))
                    record.headers().lastHeader("event-id")?.let { consumed.add(String(it.value(), Charsets.UTF_8)) }
                }
            }
        }
    }

    // 결과를 주문에 적용한다. 받아들일 수 없는 결과는 넘긴다.
    private fun apply(order: Order?, paymentId: String, outcome: String) {
        if (order == null) {
            return
        }
        synchronized(order) {
            val held = order.status == "PAYMENT_PROCESSING" && order.paymentId == paymentId
            when {
                outcome == "PAID" && held -> order.status = "PAID"
                outcome == "CANCELED" && held -> {
                    order.status = "PENDING"
                    order.paymentId = null
                }
            }
        }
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
        val match = Regex("^/internal/orders/([^/]+)/payment-admission$").find(path)
        if (match == null) {
            respond(exchange, 404, problem("ORDER-900"))
            return
        }
        val order = orders[match.groupValues[1]]
        val paymentId = text(body, "paymentId")
        admit(exchange, order, paymentId, text(body, "buyerId"), texts(body, "replaces"))
    }

    private fun admit(exchange: HttpExchange, order: Order?, paymentId: String, buyerId: String, replaces: List<String>) {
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
                // 취소된 앞 결제의 몫으로 아직 잡혀 있다. 새 결제로 바꿔 잡는다.
                order.status == "PAYMENT_PROCESSING" && order.paymentId in replaces -> order.paymentId = paymentId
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

    private fun text(body: String, name: String): String = Regex(""""$name":"([^"]*)"""").find(body)?.groupValues?.get(1) ?: ""

    // 문자열 배열 필드의 값들. 없거나 비었으면 빈 목록이다.
    private fun texts(body: String, name: String): List<String> =
        Regex(""""$name":\[([^\]]*)]""").find(body)?.groupValues?.get(1)?.let { Regex(""""([^"]*)"""").findAll(it).map { m -> m.groupValues[1] }.toList() } ?: emptyList()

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
