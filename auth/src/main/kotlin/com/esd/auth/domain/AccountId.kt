package com.esd.auth.domain

// 계정 식별자. 엔티티 대신 이 값만 Business와 api로 올라간다.
@JvmInline
value class AccountId(val value: Long)
