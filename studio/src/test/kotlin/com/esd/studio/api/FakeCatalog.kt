package com.esd.studio.api

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar

// catalog 서비스 자리에 세우는 가짜 HTTP 서버. FakeReview와 같은 구조다.
// 받은 요청을 기록하고, 정해 둔 상태 코드와 실제 catalog와 같은 모양의 본문으로 응답한다.
object FakeCatalog {
    class Received(val method: String, val path: String, val token: String?, val body: String)

    const val RELEASED_AT = "2026-12-17T01:02:03.123456Z"

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val received = CopyOnWriteArrayList<Received>()

    // 다음 요청들에 응답할 상태 코드. 실제 catalog는 새로 저장하면 201이다.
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

    // 그 프로젝트의 스냅샷을 실은 요청들.
    fun receivedFor(projectId: String): List<Received> = received.filter { it.body.contains("\"$projectId\"") }

    private fun handle(exchange: HttpExchange) {
        val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
        received.add(Received(exchange.requestMethod, exchange.requestURI.path, exchange.requestHeaders.getFirst("X-Internal-Token"), body))
        try {
            if (status in 200..299) {
                val response = """{"id":"rel_x","projectId":"prj_x","productCode":"x","contentVersion":1,"releasedAt":"$RELEASED_AT"}"""
                    .toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, response.size.toLong())
                exchange.responseBody.write(response)
            } else {
                exchange.sendResponseHeaders(status, -1)
            }
        } finally {
            exchange.close()
        }
    }
}

// 이 설정을 가져온 테스트는 studio가 가짜 catalog를 호출한다.
@TestConfiguration(proxyBeanMethods = false)
class FakeCatalogConfiguration {
    @Bean
    fun fakeCatalogUrl(): DynamicPropertyRegistrar = DynamicPropertyRegistrar { registry ->
        registry.add("catalog.url") { FakeCatalog.url }
    }
}
