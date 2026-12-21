package com.esd.auth.domain

import com.esd.auth.storage.AccountRepository
import org.springframework.stereotype.Component

// Implement 레이어. 아이디와 비밀번호가 한 계정의 것인지 확인한다(credential = 자격 증명, verify = 확인하다).
@Component
class CredentialVerifier(
    private val loginIdNormalizer: LoginIdNormalizer,
    private val accountRepository: AccountRepository,
    private val passwordHasher: PasswordHasher,
) {
    // 맞으면 그 계정의 id를 돌려준다. 없는 아이디와 틀린 비밀번호는 같은 예외다. 밖에서 둘을 구분할 수 없게 한다.
    fun verify(rawLoginId: String, rawPassword: String): AccountId {
        val credential = accountRepository.findCredentialByLoginId(loginIdNormalizer.normalize(rawLoginId))

        // 계정이 없어도 검증은 돌린다. 건너뛰면 응답 시간으로 가입 여부를 알아낼 수 있다.
        val matched = passwordHasher.matches(rawPassword, credential?.passwordHash)
        if (credential == null || !matched) {
            throw LoginFailedException()
        }
        return credential.accountId
    }
}
