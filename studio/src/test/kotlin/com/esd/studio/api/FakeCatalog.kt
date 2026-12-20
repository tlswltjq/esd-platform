package com.esd.studio.api

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar

// catalog 서비스 자리에 세우는 가짜 HTTP 서버. JDK에 든 HttpServer를 쓴다. 받은 요청을 모두 기록하고, 정해 둔 상태 코드로 답한다.
// 받은 요청을 모두 기록하고, 정해 둔 상태 코드와 본문으로 응답한다. 테스트 JVM에 하나만 뜬다.
object FakeCatalog {
    class Received(val method: String, val path: String, val token: String?, val contentType: String?, val body: String)

    // 응답에 싣는 releasedAt. 실제 catalog는 저장한 시각을 답한다.
    const val RELEASED_AT = "2026-12-17T03:04:05.123456Z"
    private const val RELEASE_BODY = """{"id":"rel_x","projectId":"prj_x","productCode":"x","contentVersion":1,"releasedAt":"$RELEASED_AT"}"""

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val received = CopyOnWriteArrayList<Received>()

    // 다음 요청들에 응답할 상태 코드와 본문. 실제 catalog는 새로 저장하면 201과 출시를 답한다.
    @Volatile
    var status: Int = 201

    @Volatile
    var body: String = RELEASE_BODY

    val url: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
    }

    fun reset() {
        status = 201
        body = RELEASE_BODY
        received.clear()
    }

    // 본문에 그 값(프로젝트 id, 출시 요청 id)이 든 요청들.
    fun receivedFor(value: String): List<Received> = received.filter { it.body.contains("\"$value\"") }

    private fun handle(exchange: HttpExchange) {
        val requestBody = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
        received.add(
            Received(
                method = exchange.requestMethod,
                path = exchange.requestURI.path,
                token = exchange.requestHeaders.getFirst("X-Internal-Token"),
                contentType = exchange.requestHeaders.getFirst("Content-Type"),
                body = requestBody,
            ),
        )
        try {
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        } finally {
            exchange.close()
        }
    }
}

// 이 설정을 가져온 테스트는 studio가 가짜 catalog를 호출한다. 가져오지 않은 테스트는 아무도 듣지 않는 주소를 호출한다.
@TestConfiguration(proxyBeanMethods = false)
class FakeCatalogConfiguration {
    @Bean
    fun fakeCatalogUrl(): DynamicPropertyRegistrar = DynamicPropertyRegistrar { registry ->
        registry.add("catalog.url") { FakeCatalog.url }
    }
}
