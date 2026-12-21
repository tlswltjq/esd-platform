package com.esd.store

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
// 넣어 둔 상품으로 GET /internal/products(상품 코드 순, after 뒤부터), GET /internal/products/{productCode}에 실제 catalog와 같은 모양으로 응답한다.
// 받은 요청을 모두 기록한다. 테스트 JVM에 하나만 뜬다.
object FakeCatalog {
    class Product(
        val productCode: String,
        val contentVersion: Long,
        val title: String = "$productCode 제목",
        val price: Long = 12000,
        val genres: List<String> = listOf("ACTION", "RPG"),
        val thumbnailUrl: String? = "https://cdn.example.com/$productCode.png",
        val firstReleasedAt: String = "2026-12-01T00:00:00Z",
        val releasedAt: String = "2026-12-10T00:00:00.123456Z",
    )

    class Received(val method: String, val path: String, val query: String?, val token: String?)

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val products = ConcurrentHashMap<String, Product>()
    val received = CopyOnWriteArrayList<Received>()

    // 0이 아니면 모든 요청에 이 상태 코드로 응답한다.
    @Volatile
    var failWith: Int = 0

    // null이 아니면 상세 응답의 본문을 이 값으로 바꾼다.
    @Volatile
    var detailBody: String? = null

    // 목록에는 있지만 상세는 404인 상품 코드.
    val missingDetails: MutableSet<String> = ConcurrentHashMap.newKeySet()

    val url: String get() = "http://127.0.0.1:${server.address.port}"

    init {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
    }

    fun reset() {
        products.clear()
        received.clear()
        missingDetails.clear()
        failWith = 0
        detailBody = null
    }

    fun put(vararg items: Product) {
        items.forEach { products[it.productCode] = it }
    }

    fun detailRequests(): List<String> = received.map { it.path }.filter { it.startsWith("/internal/products/") }

    fun listRequests(): List<Received> = received.filter { it.path == "/internal/products" }

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        received.add(Received(exchange.requestMethod, path, exchange.requestURI.query, exchange.requestHeaders.getFirst("X-Internal-Token")))
        if (failWith != 0) {
            respond(exchange, failWith, """{"code":"CATALOG-999"}""")
            return
        }
        if (path == "/internal/products") {
            val params = exchange.requestURI.query.orEmpty().split("&").filter { it.contains("=") }.associate { it.substringBefore("=") to it.substringAfter("=") }
            val after = params["after"].orEmpty()
            val size = params.getValue("size").toInt()
            val rest = products.values.sortedBy { it.productCode }.filter { it.productCode > after }
            val items = rest.take(size)
            val next = if (rest.size > size) "\"${items.last().productCode}\"" else "null"
            respond(exchange, 200, """{"items":[${items.joinToString(",") { summary(it) }}],"size":$size,"next":$next}""")
            return
        }
        val product = products[path.removePrefix("/internal/products/")]
        if (product == null || product.productCode in missingDetails) {
            respond(exchange, 404, """{"code":"CATALOG-005"}""")
            return
        }
        respond(exchange, 200, detailBody ?: detail(product))
    }

    private fun summary(p: Product): String =
        """{"productCode":"${p.productCode}","projectId":"prj_${"a".repeat(32)}","ownerId":"usr_${"a".repeat(32)}","title":"${p.title}",""" +
            """"contentVersion":${p.contentVersion},"firstReleasedAt":"${p.firstReleasedAt}","releasedAt":"${p.releasedAt}"}"""

    private fun detail(p: Product): String {
        val thumbnail = p.thumbnailUrl?.let { "\"$it\"" } ?: "null"
        val genres = p.genres.joinToString(",") { "\"$it\"" }
        return summary(p).dropLast(1) +
            ""","snapshot":{"projectId":"prj_${"a".repeat(32)}","productCode":"${p.productCode}","ownerId":"usr_${"a".repeat(32)}",""" +
            """"contentVersion":${p.contentVersion},"title":"${p.title}","shortDescription":"짧은 소개","thumbnailUrl":$thumbnail,"videoUrl":null,""" +
            """"content":"본문","price":${p.price},"currency":"KRW","genres":[$genres],"buildId":"bld_${"b".repeat(32)}","buildVersion":"1.0.0",""" +
            """"buildFileName":"game.zip","buildFileSize":1024,"buildChecksum":"${"c".repeat(64)}"}}"""
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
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

// 이 설정을 가져온 테스트는 store가 가짜 catalog를 호출한다. 가져오지 않은 테스트는 아무도 듣지 않는 주소를 호출한다.
@TestConfiguration(proxyBeanMethods = false)
class FakeCatalogConfiguration {
    @Bean
    fun fakeCatalogUrl(): DynamicPropertyRegistrar = DynamicPropertyRegistrar { registry ->
        registry.add("catalog.url") { FakeCatalog.url }
    }
}
