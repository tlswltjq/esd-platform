package com.esd.auth.application

import com.esd.auth.domain.AccountAppender
import com.esd.auth.domain.AccountId
import com.esd.auth.domain.AccountReader
import com.esd.auth.domain.DuplicateEmailException
import com.esd.auth.domain.DuplicateLoginIdException
import com.esd.auth.domain.NewAccount
import com.esd.auth.domain.PasswordHasher
import com.esd.auth.domain.SignupInputValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 가입의 흐름만 적고, 각 단계의 구현은 Implement 클래스가 맡는다.
@Service
class RegisterAccount(
    private val signupInputValidator: SignupInputValidator,
    private val accountReader: AccountReader,
    private val passwordHasher: PasswordHasher,
    private val accountAppender: AccountAppender,
) {
    // 중복 확인과 저장을 한 트랜잭션으로 묶는다.
    @Transactional
    fun execute(rawLoginId: String, rawType: String, rawEmail: String, rawPassword: String): AccountId {
        val loginId = signupInputValidator.normalizeLoginId(rawLoginId)
        val type = signupInputValidator.parseType(rawType)
        val email = signupInputValidator.normalizeEmail(rawEmail)
        signupInputValidator.validatePassword(rawPassword)

        // 로그인 아이디는 전체에서, 이메일은 같은 타입 안에서 유일하다.
        if (accountReader.existsByLoginId(loginId)) {
            throw DuplicateLoginIdException()
        }
        if (accountReader.existsByTypeAndEmail(type, email)) {
            throw DuplicateEmailException()
        }

        return accountAppender.append(NewAccount(loginId, type, email, passwordHasher.hash(rawPassword)))
    }
}
