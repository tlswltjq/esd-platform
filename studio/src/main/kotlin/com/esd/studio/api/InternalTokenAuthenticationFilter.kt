package com.esd.studio.api

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.authentication.BadCredentialsException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.web.filter.OncePerRequestFilter

// 인증: 요청의 내부 토큰(X-Internal-Token)을 확인해 "누가 불렀는가"를 Security에 알려 준다.
// 이 경로를 써도 되는지(권한)는 여기서 보지 않는다. SecurityConfiguration의 경로 규칙이 본다.
//   토큰이 없다        -> 아무도 아닌 채로 넘긴다. 열린 경로(health)는 통과하고, 나머지는 경로 규칙이 401로 막는다.
//   토큰이 틀렸다      -> 여기서 바로 401로 끝낸다. 열린 경로라도 틀린 토큰을 들고 온 요청은 받지 않는다.
//   토큰이 맞다        -> 부른 쪽(계정 또는 서비스)과 그 역할(CREATOR, SERVICE_REVIEW 등)을 SecurityContext에 넣고 넘긴다.
// 빈으로 등록하지 않는다. 빈이면 Spring Boot가 Security 밖에도 한 번 더 걸어 두 번 돈다. SecurityConfiguration이 만든다.
class InternalTokenAuthenticationFilter(
    private val internalTokenVerifier: InternalTokenVerifier,
    private val authenticationEntryPoint: AuthenticationEntryPoint,
) : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val token = request.getHeader(InternalTokenVerifier.HEADER)
        if (token != null) {
            val caller = try {
                internalTokenVerifier.verify(token)
            } catch (e: UnauthenticatedException) {
                SecurityContextHolder.clearContext()
                authenticationEntryPoint.commence(request, response, BadCredentialsException("내부 토큰 확인에 실패했다", e))
                return
            }
            // 계정이면 auth가 정한 계정 타입의 이름(MEMBER, CREATOR, REVIEWER), 서비스면 SERVICE_ + 이름이다.
            val authorities = listOf(SimpleGrantedAuthority("ROLE_" + caller.role))
            // 비밀번호 자리는 비운다. 토큰은 확인이 끝났고 뒤에서 다시 쓸 일이 없다.
            val authentication = UsernamePasswordAuthenticationToken.authenticated(caller, null, authorities)
            val context = SecurityContextHolder.createEmptyContext()
            context.authentication = authentication
            SecurityContextHolder.setContext(context)
        }
        filterChain.doFilter(request, response)
    }
}
