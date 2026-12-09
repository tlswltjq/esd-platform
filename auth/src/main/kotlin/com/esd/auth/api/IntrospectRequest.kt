package com.esd.auth.api

// data class로 두지 않는다. toString()이 토큰을 찍지 않게 한다.
class IntrospectRequest(
    val token: String,
)
