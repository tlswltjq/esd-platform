package com.esd.auth.application

import com.esd.auth.domain.AccountAppender
import com.esd.auth.domain.AccountType
import com.esd.auth.domain.NewAccount
import com.esd.auth.domain.PasswordHasher
import com.esd.auth.domain.SignupInputValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 심사자 계정이 있게 한다. 없으면 만들고, 있으면 그대로 둔다.
// 심사자는 가입으로 만들 수 없어서, 기동할 때 이 흐름으로만 생긴다.
@Service
class EnsureReviewerAccount(
    private val signupInputValidator: SignupInputValidator,
    private val passwordHasher: PasswordHasher,
    private val accountAppender: AccountAppender,
) {
    // 새로 만들었으면 true, 이미 있어서 그대로 두었으면 false를 돌려준다. 기동할 때마다 결과가 같다.
    // 인스턴스 둘이 동시에 처음 기동해도 둘 다 끝난다. 하나가 만들고 다른 하나는 false를 받는다(#465).
    // 값의 규칙은 가입과 같다. 타입만 가입에서 고를 수 없는 REVIEWER로 정해져 있다.
    @Transactional
    fun execute(rawLoginId: String, rawEmail: String, rawPassword: String): Boolean {
        val loginId = signupInputValidator.normalizeLoginId(rawLoginId)
        val email = signupInputValidator.normalizeEmail(rawEmail)
        signupInputValidator.validatePassword(rawPassword)

        // 이미 있으면 그대로 둔다. 있는지 확인하고 만드는 일은 AccountAppender가 DB의 한 문장으로 한다.
        return accountAppender.appendReviewerIfAbsent(
            NewAccount(loginId, AccountType.REVIEWER, email, passwordHasher.hash(rawPassword)),
        )
    }
}
