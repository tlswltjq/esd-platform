package com.esd.auth.domain

// 로그인 검증에 쓰는 계정의 값. data class로 두지 않는다. toString()이 해시를 찍지 않게 한다.
class AccountCredential(
    val accountId: AccountId,
    val passwordHash: String,
)
