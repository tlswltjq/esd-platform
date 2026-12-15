package com.esd.auth.domain

import java.time.Instant

// 유효한 액세스 토큰이 가리키는 것. 토큰 원문과 해시는 담지 않는다.
data class ActiveToken(
    val accountId: AccountId,
    val accountType: AccountType,
    val expiresAt: Instant,
)
