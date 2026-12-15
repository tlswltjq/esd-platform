package com.esd.gateway.authn

import com.esd.gateway.error.UpstreamErrorPolicy
import com.esd.gateway.error.UpstreamUnreachableException
import com.esd.gateway.routing.AuthServiceProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException

// auth의 POST /tokens/introspect를 부른다. 요청마다 부르고 결과를 기억해 두지 않는다(이슈 #9의 3번).
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정과 traceId 전파가 거기에 들어 있다.
@Component
class AuthTokenIntrospector(
    restClientBuilder: RestClient.Builder,
    auth: AuthServiceProperties,
) : TokenIntrospector {
    private val restClient: RestClient = restClientBuilder.baseUrl(auth.url).build()

    override fun introspect(accessToken: String): Caller? {
        val answer = try {
            restClient.post()
                .uri("/tokens/introspect")
                .contentType(MediaType.APPLICATION_JSON)
                .body(IntrospectRequest(accessToken))
                .retrieve()
                .body(IntrospectAnswer::class.java)
        } catch (e: ResourceAccessException) {
            throw UpstreamErrorPolicy.translate(e)
        } catch (e: RestClientException) {
            // auth는 유효하지 않은 토큰에도 200으로 답한다. 200이 아니거나 읽을 수 없는 답은 auth의 문제다.
            throw UpstreamUnreachableException("토큰 검사의 답을 알아들을 수 없다", e)
        } ?: throw UpstreamUnreachableException("토큰 검사의 답이 비었다")

        if (!answer.active) {
            return null
        }
        val accountId = answer.accountId ?: throw UpstreamUnreachableException("유효한 토큰인데 계정 id가 없다")
        val accountType = answer.accountType ?: throw UpstreamUnreachableException("유효한 토큰인데 계정 타입이 없다")
        return Caller(accountId = accountId, accountType = accountType)
    }

    // data class로 두지 않는다. toString()이 토큰을 찍지 않게 한다.
    private class IntrospectRequest(val token: String)

    // 만료 시각(expiresAt)도 오지만 쓰지 않는다. 요청마다 묻기 때문이다.
    private data class IntrospectAnswer(
        val active: Boolean,
        val accountId: String? = null,
        val accountType: String? = null,
    )
}
