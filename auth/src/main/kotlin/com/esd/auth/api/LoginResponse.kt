package com.esd.auth.api

// data class로 두지 않는다. toString()이 토큰을 찍지 않게 한다.
class LoginResponse(
    val accessToken: String,
    // 토큰이 유효한 시간(초).
    val expiresIn: Long,
)
