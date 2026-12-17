package com.esd.gateway.routing

import org.springframework.boot.context.properties.ConfigurationProperties

// 뒤 서비스 review의 주소와, review에게 보낼 내부 토큰의 서명 키. 환경 변수로 받는다(application.yml).
// auth, studio의 것과 모양이 같지만 키는 다르다. 한 서비스의 키로 다른 서비스를 속일 수 없게 한다.
// studio가 review를 부를 때 쓰는 키와도 다르다. review는 키의 주인으로 게이트웨이와 studio를 가린다.
@ConfigurationProperties("gateway.review")
class ReviewServiceProperties(
    val url: String,
    val internalToken: InternalToken,
) {
    class InternalToken(
        val kid: String,
        val key: String,
    )
}
