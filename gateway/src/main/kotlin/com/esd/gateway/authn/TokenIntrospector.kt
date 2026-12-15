package com.esd.gateway.authn

// 액세스 토큰이 유효한지 묻는다. 판정은 토큰을 가진 auth가 하고, 게이트웨이는 묻기만 한다.
// 다른 서비스를 부르는 호출이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 AuthTokenIntrospector다.
interface TokenIntrospector {
    // 유효하면 그 토큰의 계정 id, 아니면 null이다.
    // auth에 닿지 못하거나 답을 알아들을 수 없으면 UpstreamUnreachableException, UpstreamTimeoutException을 던진다.
    // 그때 "유효하지 않다"로 답하지 않는다. 멀쩡한 토큰을 가진 사용자가 로그아웃된 것처럼 보이게 된다.
    fun introspect(accessToken: String): String?
}
