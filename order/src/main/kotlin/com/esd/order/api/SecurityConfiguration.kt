package com.esd.order.api

import jakarta.servlet.DispatcherType
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter

// 인증과 권한의 설정을 한곳에 모은다.
//   인증(누가 불렀는가)        InternalTokenAuthenticationFilter가 내부 토큰으로 확인한다.
//   권한(이 경로를 써도 되는가)  아래 authorizeHttpRequests에 경로별로 적는다. 경로를 더할 때 여기에 한 줄을 더한다.
//   거절했을 때의 응답          SecurityProblemHandler가 401, 403을 다른 오류와 같은 모양으로 답한다.
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {
    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        internalTokenVerifier: InternalTokenVerifier,
        securityProblemHandler: SecurityProblemHandler,
    ): SecurityFilterChain {
        http
            // 브라우저가 쓰는 서비스가 아니다. 요청마다 토큰으로 확인하므로 아래 기본 동작은 모두 끈다.
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .formLogin { it.disable() }
            .httpBasic { it.disable() }
            .logout { it.disable() }
            .requestCache { it.disable() }
            .addFilterBefore(
                InternalTokenAuthenticationFilter(internalTokenVerifier, securityProblemHandler),
                UsernamePasswordAuthenticationFilter::class.java,
            )
            .authorizeHttpRequests {
                // 오류 응답을 만드는 내부 전달(/error)은 다시 막지 않는다. 처음 요청에서 이미 판단했다.
                it.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                // 기동 확인. 토큰 없이 답한다.
                it.requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                // 지표. 수집기가 토큰 없이 읽는다. 이 포트는 밖에 열지 않는다(밖에는 gateway만 연다).
                it.requestMatchers(HttpMethod.GET, "/actuator/prometheus").permitAll()
                // 결제용 내부 API는 payment만 호출한다. 키를 가진 다른 서비스와 계정은 403이다.
                it.requestMatchers(HttpMethod.POST, "/internal/orders/*/payment-admission")
                    .hasRole(ServiceCaller.role("payment"))
                // 주문의 모든 경로는 구매자(MEMBER)만 쓴다. 누구의 주문인지는 Business가 따로 확인한다.
                it.requestMatchers("/orders", "/orders/**").hasRole(MEMBER)
                // 여기에 적지 않은 경로는 아무도 쓰지 못한다. 경로를 더하고 규칙을 빠뜨리면 열리는 것이 아니라 막힌다.
                it.anyRequest().denyAll()
            }
            .exceptionHandling {
                it.authenticationEntryPoint(securityProblemHandler)
                it.accessDeniedHandler(securityProblemHandler)
            }
        return http.build()
    }

    companion object {
        // auth의 계정 타입 이름.
        private const val MEMBER = "MEMBER"
    }
}
