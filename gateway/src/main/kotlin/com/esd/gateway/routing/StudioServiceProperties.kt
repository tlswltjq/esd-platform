package com.esd.gateway.routing

import org.springframework.boot.context.properties.ConfigurationProperties

// 뒤 서비스 studio의 주소와, studio에게 보낼 내부 토큰의 서명 키. 환경 변수로 받는다(application.yml).
// auth의 것과 모양이 같지만 키는 다르다. 한 서비스의 키로 다른 서비스를 속일 수 없게 한다.
@ConfigurationProperties("gateway.studio")
class StudioServiceProperties(
    val url: String,
    val internalToken: InternalToken,
) {
    class InternalToken(
        val kid: String,
        val key: String,
    )
}
