package com.esd.order.api

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.DynamicPropertyRegistrar

// catalog 서비스 자리에 세우는 가짜 HTTP 서버. JDK의 HttpServer를 쓴다.
// 넣어 둔 상품으로 GET /internal/products/{productCode}에 실제 catalog와 같은 모양으로 응답한다.
// 받은 요청을 모두 기록한다. 테스트 JVM에 하나만 뜬다.
object FakeCatalog {
    class Product(
        val productCode: String,
        val contentVersion: Long = 3,
        val title: String = "$productCode 제목",
        val price: Long = 12000,
    )

    class Received(val method: String, val path: String, val token: String?)

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val products = ConcurrentHashMap<String, Product>()
    val received = CopyOnWriteArrayList<Received>()

    // 0이 아니면 모든 요청에 이 상태 코드로 응답한다.
    @Volatile
    var failWith: Int = 0

    // null이 아니면 응답 본문을 이 값으로 바꾼다.
    @Volatile
    var detailBody: String? = null

    // 0보다 크면 응답하기 전에 이만큼 기다린다.
    @Volatile
    var delayMillis: Long = 0

    val url: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
    }

    fun reset() {
        products.clear()
        received.clear()
        failWith = 0
        detailBody = null
        delayMillis = 0
    }

    fun put(vararg items: Product) {
        items.forEach { products[it.productCode] = it }
    }

    fun requestsFor(productCode: String): List<Received> = received.filter { it.path == "/internal/products/$productCode" }

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        received.add(Received(exchange.requestMethod, path, exchange.requestHeaders.getFirst("X-Internal-Token")))
        if (delayMillis > 0) {
            Thread.sleep(delayMillis)
        }
        if (failWith != 0) {
            respond(exchange, failWith, """{"code":"CATALOG-999"}""")
            return
        }
        val product = products[path.removePrefix("/internal/products/")]
        if (product == null) {
            respond(exchange, 404, """{"code":"CATALOG-005"}""")
            return
        }
        respond(exchange, 200, detailBody ?: detail(product))
    }

    private fun detail(p: Product): String =
        """{"productCode":"${p.productCode}","projectId":"prj_${"a".repeat(32)}","ownerId":"usr_${"a".repeat(32)}","title":"${p.title}",""" +
            """"contentVersion":${p.contentVersion},"firstReleasedAt":"2026-12-01T00:00:00Z","releasedAt":"2026-12-10T00:00:00.123456Z",""" +
            """"snapshot":{"projectId":"prj_${"a".repeat(32)}","productCode":"${p.productCode}","ownerId":"usr_${"a".repeat(32)}",""" +
            """"contentVersion":${p.contentVersion},"title":"${p.title}","shortDescription":"짧은 소개","thumbnailUrl":null,"videoUrl":null,""" +
            """"content":"본문","price":${p.price},"currency":"KRW","genres":["RPG"],"buildId":"bld_${"b".repeat(32)}","buildVersion":"1.0.0",""" +
            """"buildFileName":"game.zip","buildFileSize":1024,"buildChecksum":"${"c".repeat(64)}"}}"""

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        try {
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        } catch (e: Exception) {
            // order가 먼저 끊은 경우. 무시한다.
        } finally {
            exchange.close()
        }
    }
}

// 이 설정을 가져온 테스트는 order가 가짜 catalog를 호출한다. 가져오지 않은 테스트는 아무도 듣지 않는 주소를 호출한다.
@TestConfiguration(proxyBeanMethods = false)
class FakeCatalogConfiguration {
    @Bean
    fun fakeCatalogUrl(): DynamicPropertyRegistrar = DynamicPropertyRegistrar { registry ->
        registry.add("catalog.url") { FakeCatalog.url }
    }
}
