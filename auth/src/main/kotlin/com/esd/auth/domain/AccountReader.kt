package com.esd.auth.domain

import com.esd.auth.storage.AccountRepository
import org.springframework.stereotype.Component

// Implement 레이어. 계정 조회를 맡는다.
@Component
class AccountReader(
    private val accountRepository: AccountRepository,
) {
    // 로그인에 필요한 값만 꺼낸다. 없는 아이디면 null이다.
    fun findCredentialByLoginId(loginId: String): AccountCredential? = accountRepository.findCredentialByLoginId(loginId)

    // 없는 id면 null이다.
    fun findProfile(accountId: AccountId): AccountProfile? = accountRepository.findProfile(accountId)
}
