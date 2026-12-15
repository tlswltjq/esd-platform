package com.esd.review.api

import org.springframework.boot.context.properties.ConfigurationProperties

// 내부 토큰의 서명을 확인하는 키. 항목을 쉼표로 이어 적는다.
//   "발급자:키 식별자:비밀 값(base64)"  그 서비스의 키다. 예: "studio:k1:3q2+7w..."
//   "키 식별자:비밀 값(base64)"         발급자를 적지 않으면 gateway의 키다.
// 환경 변수 INTERNAL_TOKEN_KEYS로 받는다(application.yml). 저장소에 넣지 않는다.
// 키를 바꾸는 동안에는 새 키와 옛 키를 함께 적는다.
@ConfigurationProperties("internal-token")
class InternalTokenProperties(
    val keys: String = "",
)
