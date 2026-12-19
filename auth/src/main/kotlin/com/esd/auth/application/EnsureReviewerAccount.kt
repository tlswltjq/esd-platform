package com.esd.auth.application

import com.esd.auth.domain.AccountAppender
import com.esd.auth.domain.AccountType
import com.esd.auth.domain.DuplicateAccountChecker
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
    private val duplicateAccountChecker: DuplicateAccountChecker,
    private val passwordHasher: PasswordHasher,
    private val accountAppender: AccountAppender,
) {
    // 새로 만들었으면 true, 이미 있어서 그대로 두었으면 false를 돌려준다.
    // 값의 규칙은 가입과 같다. 타입만 가입에서 고를 수 없는 REVIEWER로 정해져 있다.
    @Transactional
    fun execute(rawLoginId: String, rawEmail: String, rawPassword: String): Boolean {
        val loginId = signupInputValidator.normalizeLoginId(rawLoginId)
        val email = signupInputValidator.normalizeEmail(rawEmail)
        signupInputValidator.validatePassword(rawPassword)

        // 이미 있으면 비밀번호와 이메일을 덮어쓰지 않는다. 기동할 때마다 결과가 같다.
        if (duplicateAccountChecker.reviewerExists(loginId)) {
            return false
        }
        duplicateAccountChecker.checkEmail(AccountType.REVIEWER, email)

        accountAppender.append(NewAccount(loginId, AccountType.REVIEWER, email, passwordHasher.hash(rawPassword)))
        return true
    }
}
