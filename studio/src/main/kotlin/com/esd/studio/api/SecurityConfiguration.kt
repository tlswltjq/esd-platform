package com.esd.studio.api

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
                // 프로젝트의 모든 경로는 창작자만 쓴다. 누구의 프로젝트인지(소유자)는 Business가 따로 확인한다.
                it.requestMatchers("/projects", "/projects/**").hasRole(CREATOR)
                // 심사 결과는 review만 알릴 수 있다. 게이트웨이는 /internal/을 밖으로 넘기지 않는다.
                it.requestMatchers(HttpMethod.POST, "/internal/review-results").hasRole(ServiceCaller.role("review"))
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
        private const val CREATOR = "CREATOR"
    }
}
