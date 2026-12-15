package com.esd.gateway.authn

import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.web.servlet.function.HandlerFilterFunction
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

// 로그인이 필요한 경로에 거는 필터를 만든다.
// 게이트웨이가 확인하는 것은 "누구인가"까지다. 그 계정이 무엇을 할 수 있는지는 자원을 가진 서비스가 확인한다.
@Component
class Authentication(
    private val tokenIntrospector: TokenIntrospector,
) {
    // 액세스 토큰을 검사하고, 통과하면 뒤 서비스에게 보낼 내부 토큰을 요청에 싣는다.
    // 토큰이 없거나 유효하지 않으면 뒤 서비스를 부르지 않고 401로 끝낸다.
    fun requireLogin(signer: InternalTokenSigner): HandlerFilterFunction<ServerResponse, ServerResponse> =
        HandlerFilterFunction { request, next ->
            val accessToken = bearerTokenOf(request) ?: throw UnauthenticatedException()
            val accountId = tokenIntrospector.introspect(accessToken) ?: throw UnauthenticatedException()

            val authenticated = ServerRequest.from(request)
                .headers { headers -> headers.set(InternalTokenSigner.HEADER, signer.sign(accountId)) }
                .build()
            next.handle(authenticated)
        }

    // "Authorization: Bearer <토큰>"에서 토큰을 꺼낸다. 모양이 다르면 null이다.
    private fun bearerTokenOf(request: ServerRequest): String? {
        val values = request.headers().header(HttpHeaders.AUTHORIZATION)
        if (values.size != 1) {
            return null
        }
        val value = values.single()
        if (!value.startsWith(BEARER_PREFIX, ignoreCase = true)) {
            return null
        }
        return value.substring(BEARER_PREFIX.length).trim().takeIf { it.isNotEmpty() }
    }

    companion object {
        private const val BEARER_PREFIX = "Bearer "
    }
}
