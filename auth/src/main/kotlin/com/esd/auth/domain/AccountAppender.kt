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

    // 기존 계정과 겹치지 않으면 저장하고 true를 돌려준다. 로그인 아이디나 (타입, 이메일)이 겹치면 저장하지 않고 false다.
    // 확인과 저장이 DB의 한 문장이라, 같은 계정의 저장이 동시에 와도 하나만 true를 받고 나머지는 예외 없이 false를 받는다.
    fun appendIfAbsent(account: NewAccount): Boolean =
        accountRepository.appendIfAbsent(AccountId.generate(), account, Instant.now(clock))
}
