package com.esd.gateway.authn

// 액세스 토큰이 가리키는 계정. auth가 알려 준 값을 해석하지 않고 그대로 뒤 서비스에 넘긴다.
data class Caller(
    val accountId: String,
    // 계정 타입의 이름(MEMBER, CREATOR). 가입 뒤에 바뀌지 않는 값이라 토큰에 실어도 낡지 않는다.
    val accountType: String,
)
