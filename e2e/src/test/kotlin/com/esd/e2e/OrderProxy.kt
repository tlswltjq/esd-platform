package com.esd.e2e

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

// payment와 order 사이에 서서 payment의 호출(admission)을 order에 그대로 넘긴다(proxy = 대신 전달하는 것).
// 주문마다 장애를 한 번 흉내 낼 수 있다. 그 주문의 다음 호출부터는 그대로 넘긴다.
// 두 서비스의 코드를 바꾸지 않고 "order는 처리했는데 payment는 답을 못 받았다"를 만든다.
class OrderProxy(private val orderUrl: String) {
    enum class Fault {
        // order가 처리한 뒤의 답을 버리고 502로 답한다. 주문은 PAYMENT_PROCESSING이 되고 결제는 PROCESSING으로 남는다.
        LOSE_ANSWER,

        // order가 처리한 뒤의 답을 늦게 넘긴다. 그동안 payment는 결제 행을 잠근 채 기다린다.
        SLOW_ANSWER,
    }

    private val faults = ConcurrentHashMap<String, Fault>()
    private val client: HttpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { server ->
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange ->
            val request = HttpRequest.newBuilder(URI.create(orderUrl + exchange.requestURI))
                .method(exchange.requestMethod, HttpRequest.BodyPublishers.ofByteArray(exchange.requestBody.readAllBytes()))
            exchange.requestHeaders.forEach { (name, values) ->
                if (name.lowercase() in FORWARDED_HEADERS) {
                    values.forEach { request.header(name, it) }
                }
            }
            val response = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray())
            // 경로는 /internal/orders/{orderId}/payment-admission이다.
            val orderId = exchange.requestURI.path.split('/').getOrNull(3)
            when (orderId?.let { faults.remove(it) }) {
                Fault.LOSE_ANSWER -> {
                    exchange.sendResponseHeaders(502, -1)
                    exchange.close()
                    return@createContext
                }
                Fault.SLOW_ANSWER -> Thread.sleep(SLOW_ANSWER_DELAY_MS)
                null -> {}
            }
            response.headers().firstValue("Content-Type").ifPresent { exchange.responseHeaders.add("Content-Type", it) }
            val body = response.body()
            exchange.sendResponseHeaders(response.statusCode(), if (body.isEmpty()) -1 else body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
    }

    val url: String get() = "http://127.0.0.1:${server.address.port}"

    fun fault(orderId: String, fault: Fault) {
        faults[orderId] = fault
    }

    companion object {
        // payment.stale.after(2초)보다 길고 payment가 order를 기다리는 상한(5초)보다 짧다.
        const val SLOW_ANSWER_DELAY_MS = 3_000L

        // order에 넘기는 header. 연결에 딸린 것(Host, Content-Length, Transfer-Encoding 등)은 HttpClient가 새로 정한다.
        private val FORWARDED_HEADERS = setOf("x-internal-token", "content-type", "accept", "traceparent")
    }
}
