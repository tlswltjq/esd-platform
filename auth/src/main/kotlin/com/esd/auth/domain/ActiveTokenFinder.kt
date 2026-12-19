package com.esd.auth.domain

import com.esd.auth.storage.AccessTokenRepository
import com.esd.auth.storage.AccountRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 받은 액세스 토큰이 유효한지 DB에서 확인한다.
@Component
class ActiveTokenFinder(
    private val accessTokenRepository: AccessTokenRepository,
    private val accountRepository: AccountRepository,
    private val clock: Clock,
) {
    // 유효하지 않으면 null이다. 없는 토큰, 만료된 토큰, 형식이 틀린 토큰을 구분하지 않는다.
    fun findActive(token: String): ActiveToken? {
        // 발급한 토큰은 43자다. 터무니없이 긴 값은 해시하지 않고 거절한다.
        if (token.isEmpty() || token.length > MAX_TOKEN_LENGTH) {
            return null
        }
        val stored = accessTokenRepository.findByTokenHash(AccessTokenIssuer.hash(token)) ?: return null
        if (!stored.expiresAt.isAfter(Instant.now(clock))) {
            return null
        }
        // 타입은 토큰이 아니라 계정에 있다. 토큰 행은 계정을 가리키기만 한다.
        val accountType = accountRepository.findType(stored.accountId) ?: return null
        return ActiveToken(accountId = stored.accountId, accountType = accountType, expiresAt = stored.expiresAt)
    }

    companion object {
        private const val MAX_TOKEN_LENGTH = 256
    }
}
