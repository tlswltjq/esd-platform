package com.esd.auth.application

import com.esd.auth.domain.AccessTokenIssuer
import com.esd.auth.domain.CredentialVerifier
import com.esd.auth.domain.IssuedToken
import org.springframework.stereotype.Service

// Business 레이어. 로그인의 흐름만 적는다.
// 트랜잭션을 열지 않는다. 읽기와 토큰 저장을 하나로 묶을 이유가 없고,
// 묶으면 비밀번호를 검증하는 동안(수십 ms) DB 커넥션을 잡고 있게 된다.
@Service
class Login(
    private val credentialVerifier: CredentialVerifier,
    private val accessTokenIssuer: AccessTokenIssuer,
) {
    fun execute(rawLoginId: String, rawPassword: String): IssuedToken {
        val accountId = credentialVerifier.verify(rawLoginId, rawPassword)
        return accessTokenIssuer.issue(accountId)
    }
}
