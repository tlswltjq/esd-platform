package com.esd.gateway.routing

import com.esd.gateway.authn.Authentication
import com.esd.gateway.authn.InternalTokenSigner
import com.esd.gateway.error.UpstreamErrorPolicy
import java.net.URI
import java.time.Clock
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
// 일부러 넣지 않은 것: auth의 POST /tokens/introspect(게이트웨이만 부른다), 뒤 서비스의 /actuator,
// 서비스끼리 부르는 /internal/ 아래의 경로(studio의 /internal/review-results, review의 /internal/review-requests),
// order의 /internal/orders/.../payment-admission, payment-result(payment만 호출한다),
// catalog의 모든 경로(/internal/releases, /internal/products). catalog는 라우팅 대상이 아니다.
// 상품 조회는 store의 /products로만 나간다.
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthServiceProperties::class, StudioServiceProperties::class, ReviewServiceProperties::class, StoreServiceProperties::class, OrderServiceProperties::class, PaymentServiceProperties::class)
class Routes(
    private val authentication: Authentication,
    private val upstreamErrorPolicy: UpstreamErrorPolicy,
    private val clock: Clock,
) {
    @Bean
    fun authRoutes(auth: AuthServiceProperties): RouterFunction<ServerResponse> {
        val authUrl = URI.create(auth.url)
        val requireLogin = authentication.requireLogin(
            InternalTokenSigner(audience = "auth", kid = auth.internalToken.kid, base64Key = auth.internalToken.key, clock = clock),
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

    // studio의 경로는 모두 로그인이 필요하다. 창작자 계정인지는 studio가 확인한다.
    @Bean
    fun studioRoutes(studio: StudioServiceProperties): RouterFunction<ServerResponse> {
        val studioUrl = URI.create(studio.url)
        val requireLogin = authentication.requireLogin(
            InternalTokenSigner(audience = "studio", kid = studio.internalToken.kid, base64Key = studio.internalToken.key, clock = clock),
        )

        val routes = listOf(
            route("studio-project-create").POST("/projects", http()),
            route("studio-project-list").GET("/projects", http()),
            route("studio-project-get").GET("/projects/{projectId}", http()),
            route("studio-store-page-update").PUT("/projects/{projectId}/store-page", http()),
            route("studio-build-register").POST("/projects/{projectId}/builds", http()),
            route("studio-review-request").POST("/projects/{projectId}/review-requests", http()),
            route("studio-release-request").POST("/projects/{projectId}/release-requests", http()),
            route("studio-release-request-get").GET("/projects/{projectId}/release-requests/{releaseRequestId}", http()),
        ).map { builder ->
            builder.before(uri(studioUrl))
                .filter(upstreamErrorPolicy)
                .filter(requireLogin)
                .build()
        }
        return routes.reduce { all, next -> all.and(next) }
    }

    // review의 경로는 모두 로그인이 필요하다. 심사자 계정인지는 review가 확인한다.
    @Bean
    fun reviewRoutes(review: ReviewServiceProperties): RouterFunction<ServerResponse> {
        val reviewUrl = URI.create(review.url)
        val requireLogin = authentication.requireLogin(
            InternalTokenSigner(audience = "review", kid = review.internalToken.kid, base64Key = review.internalToken.key, clock = clock),
        )

        val routes = listOf(
            route("review-list").GET("/reviews", http()),
            route("review-get").GET("/reviews/{reviewId}", http()),
            route("review-approve").POST("/reviews/{reviewId}/approval", http()),
            route("review-reject").POST("/reviews/{reviewId}/rejection", http()),
        ).map { builder ->
            builder.before(uri(reviewUrl))
                .filter(upstreamErrorPolicy)
                .filter(requireLogin)
                .build()
        }
        return routes.reduce { all, next -> all.and(next) }
    }

    // store의 경로는 모두 익명 조회다. 로그인을 확인하지 않고 내부 토큰도 싣지 않는다.
    // 밖에서 온 Authorization과 X-Internal-Token은 다른 경로와 같이 지워진다(ExternalCredentialHeadersFilter, UntrustedHeaderFilter).
    @Bean
    fun storeRoutes(store: StoreServiceProperties): RouterFunction<ServerResponse> {
        val storeUrl = URI.create(store.url)

        val routes = listOf(
            route("store-product-list").GET("/products", http()),
            route("store-product-get").GET("/products/{productCode}", http()),
            route("store-genre-list").GET("/genres", http()),
        ).map { builder ->
            builder.before(uri(storeUrl))
                .filter(upstreamErrorPolicy)
                .build()
        }
        return routes.reduce { all, next -> all.and(next) }
    }

    // order의 경로는 모두 로그인이 필요하다. 구매자 계정인지는 order가 확인한다.
    @Bean
    fun orderRoutes(order: OrderServiceProperties): RouterFunction<ServerResponse> {
        val orderUrl = URI.create(order.url)
        val requireLogin = authentication.requireLogin(
            InternalTokenSigner(audience = "order", kid = order.internalToken.kid, base64Key = order.internalToken.key, clock = clock),
        )

        val routes = listOf(
            route("order-create").POST("/orders", http()),
            route("order-list").GET("/orders", http()),
            route("order-get").GET("/orders/{orderId}", http()),
        ).map { builder ->
            builder.before(uri(orderUrl))
                .filter(upstreamErrorPolicy)
                .filter(requireLogin)
                .build()
        }
        return routes.reduce { all, next -> all.and(next) }
    }

    // payment의 경로는 모두 로그인이 필요하다. 구매자 계정인지는 payment가 확인한다.
    @Bean
    fun paymentRoutes(payment: PaymentServiceProperties): RouterFunction<ServerResponse> {
        val paymentUrl = URI.create(payment.url)
        val requireLogin = authentication.requireLogin(
            InternalTokenSigner(audience = "payment", kid = payment.internalToken.kid, base64Key = payment.internalToken.key, clock = clock),
        )

        val routes = listOf(
            route("wallet-get").GET("/wallet", http()),
            route("wallet-charge").POST("/wallet/charges", http()),
            route("payment-pay").POST("/payments", http()),
            route("payment-get").GET("/payments/{paymentId}", http()),
        ).map { builder ->
            builder.before(uri(paymentUrl))
                .filter(upstreamErrorPolicy)
                .filter(requireLogin)
                .build()
        }
        return routes.reduce { all, next -> all.and(next) }
    }
}
