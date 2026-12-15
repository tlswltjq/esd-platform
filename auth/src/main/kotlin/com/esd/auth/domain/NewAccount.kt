package com.esd.auth.domain

// 저장할 새 계정의 값. 검증과 정규화를 마친 값만 담는다.
// data class로 두지 않는다. toString()이 해시를 찍지 않게 한다.
class NewAccount(
    val loginId: String,
    val type: AccountType,
    val email: String,
    val passwordHash: String,
)
