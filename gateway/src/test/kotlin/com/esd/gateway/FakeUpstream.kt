package com.esd.gateway

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

// 뒤 서비스(auth, studio) 자리에 세우는 가짜 HTTP 서버. JDK에 든 HttpServer를 쓴다. 새 의존성이 없다.
// 받은 요청을 모두 기록하고, 경로마다 정해 둔 응답을 돌려준다.
class FakeUpstream {
    class Received(
        val method: String,
        val path: String,
        val headers: Map<String, List<String>>,
        val body: String,
        // 물음표 뒤의 쿼리 문자열. 없으면 null이다.
        val query: String? = null,
    ) {
        // 헤더 이름은 소문자로 찾는다.
        fun header(name: String): String? = headers[name.lowercase()]?.firstOrNull()
    }

    class Reply(val status: Int, val contentType: String? = null, val body: String = "", val delayMillis: Long = 0)

    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val replies = ConcurrentHashMap<String, Reply>()

    // 액세스 토큰 -> 계정 id. 여기에 없는 토큰은 유효하지 않은 것으로 답한다.
    val activeTokens = ConcurrentHashMap<String, String>()
    val received = CopyOnWriteArrayList<Received>()

    val port: Int get() = server.address.port

    init {
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { exchange -> handle(exchange) }
        server.start()
    }

    fun reply(path: String, reply: Reply) {
        replies[path] = reply
    }

    fun reset() {
        replies.clear()
        activeTokens.clear()
        received.clear()
    }

    fun receivedAt(path: String): List<Received> = received.filter { it.path == path }

    fun stop() = server.stop(0)

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val body = exchange.requestBody.readAllBytes().toString(Charsets.UTF_8)
        val headers = exchange.requestHeaders.entries.associate { (name, values) -> name.lowercase() to values.toList() }
        received.add(Received(exchange.requestMethod, path, headers, body, exchange.requestURI.rawQuery))

        val reply = replies[path] ?: if (path == "/tokens/introspect") introspect(body) else Reply(404, "text/html", "<h1>fake 404</h1>")
        if (reply.delayMillis > 0) {
            Thread.sleep(reply.delayMillis)
        }
        val bytes = reply.body.toByteArray(Charsets.UTF_8)
        reply.contentType?.let { exchange.responseHeaders.add("Content-Type", it) }
        try {
            exchange.sendResponseHeaders(reply.status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) {
                exchange.responseBody.use { it.write(bytes) }
            }
        } catch (e: Exception) {
            // 게이트웨이가 먼저 끊은 경우(시간 초과 테스트). 무시한다.
        } finally {
            exchange.close()
        }
    }

    // auth의 POST /tokens/introspect와 같은 모양으로 답한다.
    private fun introspect(body: String): Reply {
        val token = Regex(""""token":"([^"]*)"""").find(body)?.groupValues?.get(1)
        val accountId = activeTokens[token]
        val answer = if (accountId == null) {
            """{"active":false}"""
        } else {
            """{"active":true,"accountId":"$accountId","accountType":"CREATOR","expiresAt":"2099-01-01T00:00:00Z"}"""
        }
        return Reply(200, "application/json", answer)
    }
}
