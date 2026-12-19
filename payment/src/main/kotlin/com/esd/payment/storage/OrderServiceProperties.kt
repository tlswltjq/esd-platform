package com.esd.payment.storage

import org.springframework.boot.context.properties.ConfigurationProperties

// order 서비스의 주소와, order에게 보낼 내부 토큰의 서명 키. 환경 변수로 받는다(application.yml). 저장소에 넣지 않는다.
// 이 키는 payment와 order의 짝에만 쓴다. order의 INTERNAL_TOKEN_KEYS에 "payment:키 식별자:비밀 값"으로 같은 짝이 있어야 한다.
@ConfigurationProperties("order")
class OrderServiceProperties(
    val url: String,
    val internalToken: InternalToken,
) {
    class InternalToken(
        val kid: String,
        val key: String,
    )
}
