package com.esd.auth.domain

import org.springframework.stereotype.Service

// Business 레이어. 로그인의 흐름만 적는다.
// 트랜잭션을 열지 않는다. 읽기와 토큰 저장을 하나로 묶을 이유가 없고,
// 묶으면 비밀번호를 검증하는 동안(수십 ms) DB 커넥션을 잡고 있게 된다.
@Service
class LoginService(
    private val loginIdNormalizer: LoginIdNormalizer,
    private val accountReader: AccountReader,
    private val passwordHasher: PasswordHasher,
    private val accessTokenIssuer: AccessTokenIssuer,
) {
    fun login(rawLoginId: String, rawPassword: String): IssuedToken {
        val credential = accountReader.findCredentialByLoginId(loginIdNormalizer.normalize(rawLoginId))

        // 계정이 없어도 검증은 돌린다. 없는 아이디와 틀린 비밀번호를 밖에서 구분할 수 없게 한다.
        val matched = passwordHasher.matches(rawPassword, credential?.passwordHash)
        if (credential == null || !matched) {
            throw LoginFailedException()
        }

        return accessTokenIssuer.issue(credential.accountId)
    }
}
