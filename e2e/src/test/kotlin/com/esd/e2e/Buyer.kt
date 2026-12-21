package com.esd.e2e

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID

// 구매자 한 명. gateway가 넘긴 것처럼 내부 토큰을 붙여 order와 payment의 API를 호출한다.
class Buyer {
    val accountId: String = "usr_" + UUID.randomUUID().toString().replace("-", "")

    // 재화를 충전한다.
    fun charge(amount: Long): Answer =
        post(Platform.payments[0], "/wallet/charges", """{"requestId":"${UUID.randomUUID()}","amount":$amount}""")

    fun balance(): Long = get(Platform.payments[0], "/wallet").body["balance"].asLong()

    // 가짜 catalog의 상품 하나를 주문하고 주문 id를 돌려준다.
    fun order(): String {
        val body = """
            {"requestId":"${UUID.randomUUID()}","productCode":"e2e-${UUID.randomUUID().toString().take(8)}",
             "contentVersion":${FakeCatalog.CONTENT_VERSION},"amount":${FakeCatalog.PRICE}}
        """.trimIndent()
        val answer = post(Platform.order, "/orders", body)
        check(answer.status == 201) { "주문을 만들지 못했다. $answer" }
        return answer.body["id"].asString()
    }

    fun orderStatus(orderId: String): String = get(Platform.order, "/orders/$orderId").body["status"].asString()

    // 주문을 결제한다. instance는 요청을 받을 payment 인스턴스다.
    fun pay(orderId: String, instance: Int = 0): Answer =
        post(Platform.payments[instance], "/payments", """{"orderId":"$orderId"}""")

    fun paymentStatus(paymentId: String): String = get(Platform.payments[0], "/payments/$paymentId").body["status"].asString()

    private fun get(service: ServiceProcess, path: String): Answer = send(service, path) { it.GET() }

    private fun post(service: ServiceProcess, path: String, body: String): Answer =
        send(service, path) { it.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)) }

    private fun send(service: ServiceProcess, path: String, method: (HttpRequest.Builder) -> HttpRequest.Builder): Answer {
        val tokens = if (service === Platform.order) Platform.orderTokens else Platform.paymentTokens
        val request = HttpRequest.newBuilder(URI.create(service.url + path))
            .timeout(Duration.ofSeconds(30))
            .header("X-Internal-Token", tokens.sign(accountId))
        val response = CLIENT.send(method(request).build(), HttpResponse.BodyHandlers.ofString())
        val body = if (response.body().isBlank()) MAPPER.nullNode() else MAPPER.readTree(response.body())
        return Answer(response.statusCode(), body)
    }

    companion object {
        private val CLIENT: HttpClient = HttpClient.newHttpClient()
        val MAPPER: JsonMapper = JsonMapper.builder().build()
    }
}

data class Answer(val status: Int, val body: JsonNode)
