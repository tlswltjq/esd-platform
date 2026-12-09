package com.esd.auth.domain

// 그 id의 계정이 없다.
class AccountNotFoundException : RuntimeException("ACCOUNT_NOT_FOUND")
