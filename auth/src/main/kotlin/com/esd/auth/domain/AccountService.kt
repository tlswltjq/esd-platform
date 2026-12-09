package com.esd.auth.domain

import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 가입의 흐름만 적고, 각 단계의 구현은 Implement 클래스가 맡는다.
@Service
class AccountService(
    private val signupInputValidator: SignupInputValidator,
    private val accountReader: AccountReader,
    private val passwordHasher: PasswordHasher,
    private val accountAppender: AccountAppender,
) {
    // 중복 확인과 저장을 한 트랜잭션으로 묶는다.
    @Transactional
    fun register(rawEmail: String, rawPassword: String): AccountId {
        val email = signupInputValidator.normalizeEmail(rawEmail)
        signupInputValidator.validatePassword(rawPassword)

        if (accountReader.existsByEmail(email)) {
            throw DuplicateEmailException()
        }

        return accountAppender.append(email, passwordHasher.hash(rawPassword))
    }

    // 읽기 한 번이라 트랜잭션을 열지 않는다.
    fun profile(accountId: AccountId): AccountProfile =
        accountReader.findProfile(accountId) ?: throw AccountNotFoundException()
}
