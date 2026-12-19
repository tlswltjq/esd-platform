package com.esd.gateway

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

// 뒤 서비스(auth)가 떠 있지 않을 때. 아무도 듣지 않는 포트를 auth의 주소로 준다.
// 동기 호출에서 만나는 문제의 첫 기록이다. auth가 멈추면 게이트웨이를 지나는 모든 요청이 실패한다.
@ExtendWith(OutputCaptureExtension::class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UnreachableUpstreamTest(
    @param:LocalServerPort private val port: Int,
) {
    private val client: HttpClient = HttpClient.newHttpClient()

    @Test
    @DisplayName("뒤 서비스에 닿지 못하면 502다. 응답에 뒤 서비스의 주소를 싣지 않고, 로그에는 traceId와 함께 남긴다")
    fun answersBadGateway(output: CapturedOutput) {
        val response = send("POST", "/login", "{}", null)

        assertBadGateway(response)
        val traceId = Regex(""""traceId":"([0-9a-f]{16,32})"""").find(response.body())!!.groupValues[1]
        assertTrue(output.all.lines().any { it.contains("뒤 서비스에 닿지 못했다") && it.contains(traceId) }, "로그에 없다")
    }

    @Test
    @DisplayName("토큰 검사에서 auth에 닿지 못해도 401이 아니라 502다")
    fun answersBadGatewayForProtectedRoute() {
        assertBadGateway(send("GET", "/accounts/me", null, "Bearer some-token"))
    }

    @Test
    @DisplayName("뒤 서비스가 멈춰도 게이트웨이의 health는 UP이다")
    fun staysUp() {
        val response = send("GET", "/actuator/health", null, null)

        assertEquals(200, response.statusCode())
        assertTrue(response.body().contains("\"status\":\"UP\""), response.body())
    }

    private fun assertBadGateway(response: HttpResponse<String>) {
        assertEquals(502, response.statusCode(), response.body())
        assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""))
        assertTrue(response.body().contains("\"code\":\"GATEWAY-003\""), response.body())
        assertFalse(response.body().contains(UPSTREAM_PORT.toString()), response.body())
        assertFalse(response.body().contains("127.0.0.1"), response.body())
    }

    private fun send(method: String, path: String, body: String?, authorization: String?): HttpResponse<String> {
        val publisher = if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body)
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path")).method(method, publisher)
        if (body != null) {
            builder.header("Content-Type", "application/json")
        }
        if (authorization != null) {
            builder.header("Authorization", authorization)
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    companion object {
        val UPSTREAM_PORT: Int = GatewayTest.closedPort()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("gateway.auth.url") { "http://127.0.0.1:$UPSTREAM_PORT" }
            registry.add("gateway.auth.internal-token.kid") { GatewayTest.KID }
            registry.add("gateway.auth.internal-token.key") { GatewayTest.KEY }
            registry.add("gateway.studio.url") { "http://127.0.0.1:$UPSTREAM_PORT" }
            registry.add("gateway.studio.internal-token.kid") { GatewayTest.STUDIO_KID }
            registry.add("gateway.studio.internal-token.key") { GatewayTest.STUDIO_KEY }
            registry.add("gateway.review.url") { "http://127.0.0.1:$UPSTREAM_PORT" }
            registry.add("gateway.review.internal-token.kid") { GatewayTest.REVIEW_KID }
            registry.add("gateway.review.internal-token.key") { GatewayTest.REVIEW_KEY }
            registry.add("gateway.store.url") { "http://127.0.0.1:$UPSTREAM_PORT" }
            registry.add("gateway.order.url") { "http://127.0.0.1:$UPSTREAM_PORT" }
            registry.add("gateway.order.internal-token.kid") { GatewayTest.ORDER_KID }
            registry.add("gateway.order.internal-token.key") { GatewayTest.ORDER_KEY }
            registry.add("gateway.payment.url") { "http://127.0.0.1:$UPSTREAM_PORT" }
            registry.add("gateway.payment.internal-token.kid") { GatewayTest.PAYMENT_KID }
            registry.add("gateway.payment.internal-token.key") { GatewayTest.PAYMENT_KEY }
        }
    }
}
