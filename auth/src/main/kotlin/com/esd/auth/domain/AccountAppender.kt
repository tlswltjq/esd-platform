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

    // 그 로그인 아이디의 계정이 없으면 심사자 계정을 저장하고 true를 돌려준다(#465).
    // 이미 심사자 계정이 있으면 그대로 두고 false다. 비밀번호와 이메일을 덮어쓰지 않는다.
    // 확인과 저장이 DB의 한 문장이라, 인스턴스 둘이 동시에 기동해도 하나만 만들고 나머지는 false를 받는다.
    //   같은 아이디를 다른 타입의 계정이 쓰고 있다 -> LoginIdTakenByOtherTypeException.
    //     누가 같은 아이디로 먼저 가입해 두었다면 그 계정을 심사자로 여기면 안 된다.
    //   다른 심사자가 그 이메일을 쓰고 있다        -> DuplicateEmailException.
    fun appendReviewerIfAbsent(account: NewAccount): Boolean {
        if (accountRepository.appendIfLoginIdAbsent(AccountId.generate(), account, Instant.now(clock))) {
            return true
        }
        if (accountRepository.findTypeByLoginId(account.loginId) != AccountType.REVIEWER) {
            throw LoginIdTakenByOtherTypeException()
        }
        return false
    }
}
