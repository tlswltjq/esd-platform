package com.esd.auth.api

// data class로 두지 않는다. data class의 toString()은 비밀번호를 그대로 찍는다.
class SignupRequest(
    val loginId: String,
    // 계정 타입의 이름. MEMBER(구매자) 또는 CREATOR(창작자).
    val type: String,
    val email: String,
    val password: String,
)
