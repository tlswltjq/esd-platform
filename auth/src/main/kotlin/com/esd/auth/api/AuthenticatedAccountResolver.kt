package com.esd.auth.api

import org.springframework.context.annotation.Configuration
import org.springframework.core.MethodParameter
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

// 컨트롤러 메서드의 AuthenticatedAccount 파라미터를 채운다. 요청의 내부 토큰을 확인하고,
// 실패하면 예외를 던져 컨트롤러가 불리지 않게 한다. 예외는 ApiExceptionHandler가 401로 바꾼다.
@Configuration(proxyBeanMethods = false)
class AuthenticatedAccountResolver(
    private val internalTokenVerifier: InternalTokenVerifier,
) : HandlerMethodArgumentResolver, WebMvcConfigurer {
    override fun supportsParameter(parameter: MethodParameter): Boolean =
        parameter.parameterType == AuthenticatedAccount::class.java

    override fun resolveArgument(
        parameter: MethodParameter,
        mavContainer: ModelAndViewContainer?,
        webRequest: NativeWebRequest,
        binderFactory: WebDataBinderFactory?,
    ): Any = AuthenticatedAccount(internalTokenVerifier.verify(webRequest.getHeader(InternalTokenVerifier.HEADER)))

    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers.add(this)
    }
}
