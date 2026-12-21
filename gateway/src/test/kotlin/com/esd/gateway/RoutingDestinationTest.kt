package com.esd.gateway

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

// 경로마다 요청이 어느 뒤 서비스에 도착하는지 확인한다(#475).
// GatewayTest는 모든 뒤 서비스 자리에 가짜 서버 하나를 세워서, 목적지 주소를 다른 서비스로 잘못 적어도 구분하지 못한다.
// 여기서는 서비스마다 가짜 서버를 따로 세운다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RoutingDestinationTest(
    @param:LocalServerPort private val port: Int,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @BeforeEach
    fun reset() {
        upstreams.values.forEach { it.reset() }
        upstreams.getValue("auth").activeTokens[TOKEN] = "usr_" + "a".repeat(32)
    }

    @Test
    @DisplayName("토큰이 필요 없는 경로는 그 서비스에만 도착하고 auth의 토큰 검사를 부르지 않는다")
    fun publicRoutesReachTheirService() {
        listOf(
            Route("POST", "/accounts", "auth"),
            Route("POST", "/login", "auth"),
            Route("GET", "/products", "store"),
            Route("GET", "/products/game-a", "store"),
            Route("GET", "/genres", "store"),
        ).forEach { route ->
            upstreams.values.forEach { it.received.clear() }

            send(route, token = null)

            assertEquals(mapOf(route.service to listOf(route.path)), arrivals(), route.toString())
        }
    }

    @Test
    @DisplayName("로그인이 필요한 경로는 auth에 토큰 검사가 한 번 가고, 업무 요청은 그 서비스에만 도착한다")
    fun protectedRoutesReachTheirService() {
        listOf(
            Route("GET", "/accounts/me", "auth"),
            Route("POST", "/projects", "studio"),
            Route("GET", "/projects", "studio"),
            Route("GET", "/projects/$ID", "studio"),
            Route("PUT", "/projects/$ID/store-page", "studio"),
            Route("POST", "/projects/$ID/builds", "studio"),
            Route("POST", "/projects/$ID/review-requests", "studio"),
            Route("POST", "/projects/$ID/release-requests", "studio"),
            Route("GET", "/projects/$ID/release-requests/$ID", "studio"),
            Route("GET", "/reviews", "review"),
            Route("GET", "/reviews/$ID", "review"),
            Route("POST", "/reviews/$ID/approval", "review"),
            Route("POST", "/reviews/$ID/rejection", "review"),
            Route("POST", "/orders", "order"),
            Route("GET", "/orders", "order"),
            Route("GET", "/orders/$ID", "order"),
            Route("GET", "/wallet", "payment"),
            Route("POST", "/wallet/charges", "payment"),
            Route("POST", "/payments", "payment"),
            Route("GET", "/payments/$ID", "payment"),
        ).forEach { route ->
            upstreams.values.forEach { it.received.clear() }

            send(route, token = TOKEN)

            // 토큰 검사는 auth에만, 업무 요청은 그 서비스에만 간다. auth의 경로면 둘 다 auth다.
            val expected = mutableMapOf("auth" to listOf("/tokens/introspect"))
            expected[route.service] = expected[route.service].orEmpty() + route.path
            assertEquals(expected, arrivals(), route.toString())
        }
    }

    // 서비스 이름 -> 그 가짜 서버가 받은 경로. 아무것도 받지 않은 서비스는 뺀다.
    private fun arrivals(): Map<String, List<String>> =
        upstreams.mapValues { (_, upstream) -> upstream.received.map { it.path } }.filterValues { it.isNotEmpty() }

    private fun send(route: Route, token: String?): HttpResponse<String> {
        val hasBody = route.method != "GET"
        val publisher = if (hasBody) HttpRequest.BodyPublishers.ofString("{}") else HttpRequest.BodyPublishers.noBody()
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port${route.path}")).method(route.method, publisher)
        if (hasBody) {
            builder.header("Content-Type", "application/json")
        }
        token?.let { builder.header("Authorization", "Bearer $it") }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    private data class Route(val method: String, val path: String, val service: String)

    companion object {
        private const val TOKEN = "routing-test-token"
        private const val ID = "id-1"

        // 테스트용 키. base64로 적은 32바이트다. 운영 키가 아니다.
        private const val KEY = "dGVzdC1rZXktMS10ZXN0LWtleS0xLXRlc3Qta2V5LTE="

        // 서비스마다 가짜 서버 하나.
        val upstreams: Map<String, FakeUpstream> = listOf("auth", "studio", "review", "store", "order", "payment").associateWith { FakeUpstream() }

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            upstreams.forEach { (service, upstream) ->
                registry.add("gateway.$service.url") { "http://127.0.0.1:${upstream.port}" }
                if (service != "store") {
                    registry.add("gateway.$service.internal-token.kid") { "test-$service-key" }
                    registry.add("gateway.$service.internal-token.key") { KEY }
                }
            }
        }

        @JvmStatic
        @AfterAll
        fun stopUpstreams() = upstreams.values.forEach { it.stop() }
    }
}
