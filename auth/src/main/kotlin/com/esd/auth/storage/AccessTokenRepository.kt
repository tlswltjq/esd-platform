package com.esd.auth.storage

import com.esd.auth.domain.AccountId
import com.esd.auth.domain.AccessToken
import java.time.Instant
import org.springframework.stereotype.Repository

// Data Access 레이어. 액세스 토큰의 저장소다. table access_token을 읽고 쓴다. 토큰 원문은 저장하지 않고 해시만 저장한다.
@Repository
class AccessTokenRepository(
    private val accessTokenJpaRepository: AccessTokenJpaRepository,
) {
    // 한 줄 쓰기다. 리포지토리의 save가 여는 트랜잭션으로 충분하다.
    fun append(tokenHash: String, accountId: AccountId, expiresAt: Instant, createdAt: Instant) {
        accessTokenJpaRepository.save(
            AccessTokenEntity(tokenHash = tokenHash, accountId = accountId.value, expiresAt = expiresAt, createdAt = createdAt),
        )
    }

    // 그 해시의 토큰. 없으면 null이다. 만료됐는지는 보지 않는다.
    fun findByTokenHash(tokenHash: String): AccessToken? =
        accessTokenJpaRepository.findByTokenHash(tokenHash)?.let { AccessToken(AccountId(it.accountId), it.expiresAt) }
}
