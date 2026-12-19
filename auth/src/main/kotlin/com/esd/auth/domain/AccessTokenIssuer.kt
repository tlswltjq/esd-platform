package com.esd.auth.domain

import com.esd.auth.storage.AccessTokenRepository
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.HexFormat
import org.springframework.stereotype.Component

// Implement 레이어. 액세스 토큰을 만들고 저장한다.
@Component
class AccessTokenIssuer(
    private val accessTokenRepository: AccessTokenRepository,
    private val clock: Clock,
) {
    private val random = SecureRandom()

    fun issue(accountId: AccountId): IssuedToken {
        val token = newToken()
        val now = Instant.now(clock)
        // 원문은 저장하지 않는다. 해시만 저장한다.
        accessTokenRepository.append(hash(token), accountId, now.plus(LIFETIME), now)
        return IssuedToken(value = token, expiresInSeconds = LIFETIME.seconds)
    }

    // 무작위 256비트. 뜻이 없는 값이라 받은 쪽은 DB 조회로만 누구의 토큰인지 알 수 있다.
    private fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        val LIFETIME: Duration = Duration.ofHours(1)
        private const val TOKEN_BYTES = 32

        // 토큰은 충분히 긴 무작위 값이라 추측할 수 없다. 비밀번호와 달리 느린 해시가 필요 없다.
        fun hash(token: String): String =
            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)))
    }
}
