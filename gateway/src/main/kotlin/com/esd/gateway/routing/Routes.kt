package com.esd.gateway.routing

import com.esd.gateway.authn.Authentication
import com.esd.gateway.authn.InternalTokenSigner
import com.esd.gateway.error.UpstreamErrorPolicy
import java.net.URI
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.cloud.gateway.server.mvc.filter.BeforeFilterFunctions.uri
import org.springframework.cloud.gateway.server.mvc.handler.GatewayRouterFunctions.route
import org.springframework.cloud.gateway.server.mvc.handler.HandlerFunctions.http
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.function.RouterFunction
import org.springframework.web.servlet.function.ServerResponse

// 밖에 여는 경로의 전체 목록. 여기에 적은 경로와 메서드만 뒤 서비스로 넘긴다. 나머지는 게이트웨이가 404로 답한다.
// 뒤 서비스에 API를 더해도 여기에 적기 전에는 밖에 열리지 않는다.
// 밖의 경로는 뒤 서비스의 경로와 같다. 클라이언트는 어느 서비스가 답하는지 몰라도 된다.
//
// 일부러 넣지 않은 것: auth의 POST /tokens/introspect(게이트웨이만 부른다), 뒤 서비스의 /actuator.
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthServiceProperties::class)
class Routes(
    private val authentication: Authentication,
    private val upstreamErrorPolicy: UpstreamErrorPolicy,
) {
    @Bean
    fun authRoutes(auth: AuthServiceProperties): RouterFunction<ServerResponse> {
        val authUrl = URI.create(auth.url)
        val requireLogin = authentication.requireLogin(
            InternalTokenSigner(audience = "auth", kid = auth.internalToken.kid, base64Key = auth.internalToken.key),
        )

        // 로그인 없이 부르는 경로
        val signup = route("auth-signup").POST("/accounts", http())
            .before(uri(authUrl))
            .filter(upstreamErrorPolicy)
            .build()
        val login = route("auth-login").POST("/login", http())
            .before(uri(authUrl))
            .filter(upstreamErrorPolicy)
            .build()

        // 로그인이 필요한 경로
        val me = route("auth-me").GET("/accounts/me", http())
            .before(uri(authUrl))
            .filter(upstreamErrorPolicy)
            .filter(requireLogin)
            .build()

        return signup.and(login).and(me)
    }
}
