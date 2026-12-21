package com.esd.e2e

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress

// catalog 대신 order의 상품 조회에 답한다. 어떤 상품 코드든 같은 가격의 상품이 있다고 답한다.
// 이 테스트가 보는 것은 payment와 order 사이라서 catalog는 띄우지 않는다.
object FakeCatalog {
    const val CONTENT_VERSION = 1L
    const val PRICE = 5_000L

    private val server: HttpServer by lazy {
        HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { server ->
            server.createContext("/internal/products/") { exchange ->
                val productCode = exchange.requestURI.path.substringAfterLast('/')
                val body = """
                    {"productCode":"$productCode","contentVersion":$CONTENT_VERSION,
                     "snapshot":{"title":"e2e 상품","price":$PRICE,"currency":"KRW"}}
                """.trimIndent().toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
        }
    }

    val url: String get() = "http://127.0.0.1:${server.address.port}"
}
