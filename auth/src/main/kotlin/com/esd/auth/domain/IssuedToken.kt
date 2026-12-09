package com.esd.auth.domain

// 방금 발급한 액세스 토큰. 원문은 여기에만 있고 DB에는 해시만 남는다.
// data class로 두지 않는다. toString()이 토큰을 찍지 않게 한다.
class IssuedToken(
    val value: String,
    val expiresInSeconds: Long,
)
