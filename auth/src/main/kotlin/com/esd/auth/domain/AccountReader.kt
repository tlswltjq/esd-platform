package com.esd.auth.domain

import com.esd.auth.storage.AccountRepository
import org.springframework.stereotype.Component

// Implement 레이어. 계정 조회를 맡는다.
@Component
class AccountReader(
    private val accountRepository: AccountRepository,
) {
    fun existsByLoginId(loginId: String): Boolean = accountRepository.existsByLoginId(loginId)

    fun existsByTypeAndEmail(type: AccountType, email: String): Boolean =
        accountRepository.existsByTypeAndEmail(type.name, email)

    // 로그인에 필요한 값만 꺼낸다. 없는 아이디면 null이다.
    fun findCredentialByLoginId(loginId: String): AccountCredential? =
        accountRepository.findByLoginId(loginId)?.let { account ->
            AccountCredential(accountId = AccountId(account.accountId), passwordHash = account.passwordHash)
        }

    // 없는 아이디면 null이다.
    fun findTypeByLoginId(loginId: String): AccountType? =
        accountRepository.findByLoginId(loginId)?.let { AccountType.valueOf(it.type) }

    // 없는 id면 null이다.
    fun findProfile(accountId: AccountId): AccountProfile? =
        accountRepository.findById(accountId.value).orElse(null)?.let { account ->
            AccountProfile(
                accountId = accountId,
                loginId = account.loginId,
                type = AccountType.valueOf(account.type),
                email = account.email,
            )
        }

    // 없는 id면 null이다.
    fun findType(accountId: AccountId): AccountType? =
        accountRepository.findById(accountId.value).orElse(null)?.let { AccountType.valueOf(it.type) }
}
