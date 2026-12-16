package com.esd.review.api

import org.springframework.context.annotation.Configuration
import org.springframework.core.MethodParameter
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

// 컨트롤러 메서드의 AuthenticatedStudio 파라미터를 채운다. 요청의 내부 토큰을 확인하고,
// 실패하면 예외를 던져 컨트롤러가 불리지 않게 한다. 예외는 ApiExceptionHandler가 401, 403으로 바꾼다.
// 어느 서비스인지(인증)는 토큰이 밝히고, 그 서비스가 이 경로를 써도 되는지(권한)는 여기서 확인한다.
@Configuration(proxyBeanMethods = false)
class AuthenticatedStudioResolver(
    private val internalTokenVerifier: InternalTokenVerifier,
) : HandlerMethodArgumentResolver, WebMvcConfigurer {
    override fun supportsParameter(parameter: MethodParameter): Boolean =
        parameter.parameterType == AuthenticatedStudio::class.java

    override fun resolveArgument(
        parameter: MethodParameter,
        mavContainer: ModelAndViewContainer?,
        webRequest: NativeWebRequest,
        binderFactory: WebDataBinderFactory?,
    ): Any {
        val caller = internalTokenVerifier.verifyService(webRequest.getHeader(InternalTokenVerifier.HEADER))
        // 키를 가진 다른 서비스가 생겨도 심사 요청은 studio만 보낼 수 있다.
        if (caller.name != STUDIO) {
            throw StudioOnlyException()
        }
        return AuthenticatedStudio()
    }

    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers.add(this)
    }

    companion object {
        private const val STUDIO = "studio"
    }
}

// 확인된 서비스이지만 studio가 아니다.
class StudioOnlyException : RuntimeException("STUDIO_ONLY")
