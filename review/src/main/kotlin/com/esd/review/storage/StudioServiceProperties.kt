package com.esd.review.storage

import org.springframework.boot.context.properties.ConfigurationProperties

// studio 서비스의 주소와, studio에게 보낼 내부 토큰의 서명 키. 환경 변수로 받는다(application.yml). 저장소에 넣지 않는다.
// 이 키는 review와 studio의 짝에만 쓴다. studio의 INTERNAL_TOKEN_KEYS에 "review:키 식별자:비밀 값"으로 같은 짝이 있어야 한다.
// studio가 review를 부를 때 쓰는 키와는 다른 키다. 방향마다 키가 하나다.
@ConfigurationProperties("studio")
class StudioServiceProperties(
    val url: String,
    val internalToken: InternalToken,
) {
    class InternalToken(
        val kid: String,
        val key: String,
    )
}
