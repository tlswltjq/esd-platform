package com.esd.auth.domain

import com.esd.auth.storage.AccountRepository
import org.springframework.stereotype.Component

// Implement 레이어. 계정 조회를 맡는다.
@Component
class AccountReader(
    private val accountRepository: AccountRepository,
) {
    fun existsByEmail(email: String): Boolean = accountRepository.existsByEmail(email)

    // 로그인에 필요한 값만 꺼낸다. 없는 이메일이면 null이다.
    fun findCredentialByEmail(email: String): AccountCredential? =
        accountRepository.findByEmail(email)?.let { account ->
            AccountCredential(
                accountId = AccountId(checkNotNull(account.id) { "읽은 계정에 id가 없습니다." }),
                passwordHash = account.passwordHash,
            )
        }

    // 없는 id면 null이다.
    fun findProfile(accountId: AccountId): AccountProfile? =
        accountRepository.findById(accountId.value).orElse(null)?.let { account ->
            AccountProfile(accountId = accountId, email = account.email)
        }
}
