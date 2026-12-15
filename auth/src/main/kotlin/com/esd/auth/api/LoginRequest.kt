package com.esd.auth.api

// data class로 두지 않는다. data class의 toString()은 비밀번호를 그대로 찍는다.
class LoginRequest(
    val loginId: String,
    val password: String,
)
