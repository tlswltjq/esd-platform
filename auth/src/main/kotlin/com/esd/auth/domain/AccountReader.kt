package com.esd.auth.domain

import com.esd.auth.storage.AccountRepository
import org.springframework.stereotype.Component

// Implement 레이어. 계정 조회를 맡는다.
@Component
class AccountReader(
    private val accountRepository: AccountRepository,
) {
    fun existsByEmail(email: String): Boolean = accountRepository.existsByEmail(email)
}
