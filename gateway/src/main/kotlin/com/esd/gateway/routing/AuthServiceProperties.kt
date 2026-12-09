package com.esd.gateway.routing

import org.springframework.boot.context.properties.ConfigurationProperties

// 뒤 서비스 auth의 주소와, auth에게 보낼 내부 토큰의 서명 키. 환경 변수로 받는다(application.yml).
@ConfigurationProperties("gateway.auth")
class AuthServiceProperties(
    val url: String,
    val internalToken: InternalToken,
) {
    class InternalToken(
        val kid: String,
        val key: String,
    )
}
