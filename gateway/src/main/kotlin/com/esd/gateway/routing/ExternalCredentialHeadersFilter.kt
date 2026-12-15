package com.esd.gateway.routing

import org.springframework.cloud.gateway.server.mvc.filter.HttpHeadersFilter
import org.springframework.http.HttpHeaders
import org.springframework.stereotype.Component
import org.springframework.web.servlet.function.ServerRequest

// 뒤 서비스로 넘기는 모든 요청에서 Authorization 헤더를 뺀다.
// 밖에서 쓰는 액세스 토큰은 게이트웨이에서 멈춘다. 뒤 서비스는 내부 토큰만 본다.
@Component
class ExternalCredentialHeadersFilter : HttpHeadersFilter.RequestHttpHeadersFilter {
    override fun apply(input: HttpHeaders, request: ServerRequest): HttpHeaders {
        val filtered = HttpHeaders()
        input.headerSet().forEach { (name, values) ->
            if (!name.equals(HttpHeaders.AUTHORIZATION, ignoreCase = true)) {
                filtered.addAll(name, values)
            }
        }
        return filtered
    }
}
