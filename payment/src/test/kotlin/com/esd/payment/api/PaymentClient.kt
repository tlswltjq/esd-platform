package com.esd.payment.api

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

// API 테스트가 실제 포트의 payment를 HTTP로 호출할 때 쓴다. 게이트웨이 대신 테스트가 서명한 내부 토큰을 싣는다.
class PaymentClient(private val port: Int) {
    private val client: HttpClient = HttpClient.newHttpClient()

    fun get(path: String, token: String? = memberToken()): HttpResponse<String> = send("GET", path, null, token)

    fun post(path: String, body: String, token: String? = memberToken()): HttpResponse<String> = send("POST", path, body, token)

    fun charge(amount: Long, requestId: String = UUID.randomUUID().toString(), token: String? = memberToken()): HttpResponse<String> =
        post("/wallet/charges", """{"requestId":"$requestId","amount":$amount}""", token)

    fun pay(orderId: String, token: String? = memberToken()): HttpResponse<String> =
        post("/payments", """{"orderId":"$orderId"}""", token)

    private fun send(method: String, path: String, body: String?, token: String?): HttpResponse<String> {
        val publisher = body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()
        val builder = HttpRequest.newBuilder(URI("http://localhost:$port$path")).method(method, publisher)
        if (body != null) {
            builder.header("Content-Type", "application/json")
        }
        if (token != null) {
            builder.header("X-Internal-Token", token)
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString())
    }

    companion object {
        const val BUYER_A = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val BUYER_B = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"

        fun memberToken(accountId: String = BUYER_A): String = InternalTokens.sign(subject = accountId, accountType = "MEMBER")

        fun newBuyer(): String = "usr_" + UUID.randomUUID().toString().replace("-", "")

        // 응답 JSON에서 숫자 필드 하나를 꺼낸다. 처음 나오는 것을 쓴다.
        fun number(response: HttpResponse<String>, name: String): Long =
            Regex(""""$name":(-?\d+)""").find(response.body())?.groupValues?.get(1)?.toLong()
                ?: throw AssertionError("'$name'이 없다: ${response.body()}")

        // 응답 JSON에서 문자열 필드 하나를 꺼낸다. 처음 나오는 것을 쓴다.
        fun field(response: HttpResponse<String>, name: String): String =
            Regex(""""$name":"([^"]*)"""").find(response.body())?.groupValues?.get(1)
                ?: throw AssertionError("'$name'이 없다: ${response.body()}")

        fun assertProblem(response: HttpResponse<String>, status: Int, code: String) {
            assertEquals(status, response.statusCode(), response.body())
            assertEquals("application/problem+json", response.headers().firstValue("Content-Type").orElse(""))
            assertTrue(response.body().contains("\"code\":\"$code\""), response.body())
        }
    }
}
