package com.esd.catalog.api

import jakarta.servlet.DispatcherType
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter

// 인증과 권한의 설정을 한곳에 모은다.
//   인증  InternalTokenAuthenticationFilter가 내부 토큰으로 호출 서비스를 확인한다.
//   권한  아래 authorizeHttpRequests에 경로별로 적는다. 경로를 더할 때 여기에 한 줄을 더한다.
//   거절  SecurityProblemHandler가 401, 403을 다른 오류와 같은 모양으로 답한다.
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
                // 출시는 studio만 넘길 수 있다. 키를 가진 다른 서비스는 403이다.
                it.requestMatchers(HttpMethod.POST, "/internal/releases").hasRole(ServiceCaller.role("studio"))
                // 상품 조회는 키가 등록된 서비스면 된다. 조회할 서비스는 INTERNAL_TOKEN_KEYS에 키를 등록해 정한다.
                it.requestMatchers(HttpMethod.GET, "/internal/products", "/internal/products/*").authenticated()
                // 여기에 적지 않은 경로는 아무도 쓰지 못한다. 규칙을 빠뜨린 경로는 막힌다.
                it.anyRequest().denyAll()
            }
            .exceptionHandling {
                it.authenticationEntryPoint(securityProblemHandler)
                it.accessDeniedHandler(securityProblemHandler)
            }
        return http.build()
    }
}
