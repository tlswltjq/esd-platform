package com.esd.order.storage

import org.springframework.boot.context.properties.ConfigurationProperties

// catalog 서비스의 주소와, catalog에게 보낼 내부 토큰의 서명 키. 환경 변수로 받는다(application.yml). 저장소에 넣지 않는다.
// 이 키는 order와 catalog의 짝에만 쓴다. catalog의 INTERNAL_TOKEN_KEYS에 "order:키 식별자:비밀 값"으로 같은 짝이 있어야 한다.
@ConfigurationProperties("catalog")
class CatalogServiceProperties(
    val url: String,
    val internalToken: InternalToken,
) {
    class InternalToken(
        val kid: String,
        val key: String,
    )
}
