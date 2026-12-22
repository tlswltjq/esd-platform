package com.esd.auth.domain

import com.esd.auth.storage.AccountRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 계정 저장을 맡는다. 계정 id를 만들어 붙인다.
@Component
class AccountAppender(
    private val accountRepository: AccountRepository,
    private val clock: Clock,
) {
    // 중복 확인을 동시에 통과한 요청은 저장할 때 걸린다. DuplicateLoginIdException이나 DuplicateEmailException이다.
    fun append(account: NewAccount): AccountId {
        val accountId = AccountId.generate()
        accountRepository.append(accountId, account, Instant.now(clock))
        return accountId
    }
}
