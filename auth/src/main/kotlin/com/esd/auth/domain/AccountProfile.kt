package com.esd.auth.domain

// 계정이 자기 자신에 대해 볼 수 있는 값.
data class AccountProfile(
    val accountId: AccountId,
    val loginId: String,
    val type: AccountType,
    val email: String,
)
