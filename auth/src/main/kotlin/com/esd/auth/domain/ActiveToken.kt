package com.esd.auth.domain

import java.time.Instant

// 유효한 액세스 토큰이 가리키는 것. 토큰 원문과 해시는 담지 않는다.
data class ActiveToken(
    val accountId: AccountId,
    val accountType: AccountType,
    val expiresAt: Instant,
)

// 저장된 액세스 토큰 한 건. 누구의 토큰이고 언제 만료되는지만 담는다. 만료됐을 수도 있다.
data class StoredToken(
    val accountId: AccountId,
    val expiresAt: Instant,
)
