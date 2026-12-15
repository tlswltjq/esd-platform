package com.esd.studio.api

import org.springframework.context.annotation.Configuration
import org.springframework.core.MethodParameter
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

// 컨트롤러 메서드의 AuthenticatedCreator 파라미터를 채운다. 요청의 내부 토큰을 확인하고,
// 실패하면 예외를 던져 컨트롤러가 불리지 않게 한다. 예외는 ApiExceptionHandler가 401, 403으로 바꾼다.
// studio는 창작자만 쓴다. 누구인지(인증)는 게이트웨이가 확인하고, 써도 되는지(권한)는 여기서 확인한다.
@Configuration(proxyBeanMethods = false)
class AuthenticatedCreatorResolver(
    private val internalTokenVerifier: InternalTokenVerifier,
) : HandlerMethodArgumentResolver, WebMvcConfigurer {
    override fun supportsParameter(parameter: MethodParameter): Boolean =
        parameter.parameterType == AuthenticatedCreator::class.java

    override fun resolveArgument(
        parameter: MethodParameter,
        mavContainer: ModelAndViewContainer?,
        webRequest: NativeWebRequest,
        binderFactory: WebDataBinderFactory?,
    ): Any {
        val caller = internalTokenVerifier.verify(webRequest.getHeader(InternalTokenVerifier.HEADER))
        if (caller.accountType != CREATOR) {
            throw CreatorOnlyException()
        }
        return AuthenticatedCreator(caller.accountId)
    }

    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        resolvers.add(this)
    }

    companion object {
        // auth의 계정 타입 이름.
        private const val CREATOR = "CREATOR"
    }
}
