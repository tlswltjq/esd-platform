package com.esd.studio.api

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar

// review 서비스 자리에 세우는 가짜 HTTP 서버. JDK에 든 HttpServer를 쓴다. 새 의존성이 없다.
// 받은 요청을 모두 기록하고, 정해 둔 상태 코드로 답한다. 테스트 JVM에 하나만 뜬다.
object FakeReview {
    class Received(val method: String, val path: String, val token: String?, val contentType: String?, val body: String)

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val received = CopyOnWriteArrayList<Received>()

    // 다음 요청들에 답할 상태 코드. 실제 review는 새로 저장하면 201로 답한다.
    @Volatile
    var status: Int = 201

    val url: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
    }

    fun reset() {
        status = 201
        received.clear()
    }

    // 그 심사 요청 id로 온 요청들.
    fun receivedFor(reviewRequestId: String): List<Received> = received.filter { it.body.contains("\"$reviewRequestId\"") }

    private fun handle(exchange: HttpExchange) {
        val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
        received.add(
            Received(
                method = exchange.requestMethod,
                path = exchange.requestURI.path,
                token = exchange.requestHeaders.getFirst("X-Internal-Token"),
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
                body = body,
            ),
        )
        try {
            exchange.sendResponseHeaders(status, -1)
        } finally {
            exchange.close()
        }
    }
}

// 이 설정을 가져온 테스트는 studio가 가짜 review를 부른다. 가져오지 않은 테스트는 아무도 듣지 않는 주소를 부른다.
@TestConfiguration(proxyBeanMethods = false)
class FakeReviewConfiguration {
    @Bean
    fun fakeReviewUrl(): DynamicPropertyRegistrar = DynamicPropertyRegistrar { registry ->
        registry.add("review.url") { FakeReview.url }
    }
}
