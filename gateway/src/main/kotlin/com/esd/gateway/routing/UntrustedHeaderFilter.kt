package com.esd.gateway.routing

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import java.util.Collections
import java.util.Enumeration
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

// 밖에서 들어온 요청에서, 게이트웨이만 써야 하는 헤더를 지운다. 다른 어떤 처리보다 먼저 돈다.
//   X-Internal-Token       게이트웨이가 서명해 싣는 내부 토큰. 밖에서 온 것을 뒤로 넘기지 않는다
//   traceparent, b3 등     추적 헤더. 밖에서 온 값을 이어받으면 남이 고른 traceId가 우리 로그에 찍힌다.
//                          지우면 게이트웨이가 traceId를 새로 시작한다(이슈 #9의 9번)
// 경로마다 따로 걸지 않고 서블릿 필터로 둔다. 경로를 더할 때 빠뜨릴 수 없다.
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class UntrustedHeaderFilter : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        filterChain.doFilter(WithoutUntrustedHeaders(request), response)
    }

    private class WithoutUntrustedHeaders(request: HttpServletRequest) : HttpServletRequestWrapper(request) {
        override fun getHeader(name: String): String? = if (isUntrusted(name)) null else super.getHeader(name)

        override fun getHeaders(name: String): Enumeration<String> =
            if (isUntrusted(name)) Collections.emptyEnumeration() else super.getHeaders(name)

        override fun getHeaderNames(): Enumeration<String> =
            Collections.enumeration(super.getHeaderNames().toList().filterNot { isUntrusted(it) })

        override fun getIntHeader(name: String): Int = if (isUntrusted(name)) -1 else super.getIntHeader(name)

        override fun getDateHeader(name: String): Long = if (isUntrusted(name)) -1 else super.getDateHeader(name)
    }

    companion object {
        private val UNTRUSTED = setOf("x-internal-token", "traceparent", "tracestate", "baggage", "b3")

        private fun isUntrusted(name: String): Boolean {
            val lower = name.lowercase()
            return lower in UNTRUSTED || lower.startsWith("x-b3-")
        }
    }
}
