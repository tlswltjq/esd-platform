package com.esd.auth.api

import com.esd.auth.domain.AccountId
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component

// 게이트웨이가 서명한 내부 토큰(JWT, HS256)을 확인하고 계정 id를 꺼낸다.
// 게이트웨이와 맺은 약속(이슈 #9):
//   헤더   X-Internal-Token
//   서명   HS256. 키는 서비스마다 다르고, 토큰의 kid로 고른다
//   iss    "gateway"
//   aud    "auth". 다른 서비스에게 간 토큰을 여기서 다시 쓰지 못하게 한다
//   sub    계정 id
//   exp    발급 뒤 60초
// 이 코드는 서비스마다 다시 쓴다. 서비스 사이에 코드를 공유하지 않는다.
@Component
@EnableConfigurationProperties(InternalTokenProperties::class)
class InternalTokenVerifier(
    properties: InternalTokenProperties,
    private val clock: Clock,
) {
    private val verifiers: Map<String, MACVerifier> = properties.keys.split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .associate { entry ->
            val kid = entry.substringBefore(":", "")
            // 키 값은 메시지에 넣지 않는다.
            check(kid.isNotEmpty()) { "내부 토큰 키는 '키 식별자:비밀 값' 모양이어야 합니다." }
            val key = try {
                Base64.getDecoder().decode(entry.substringAfter(":"))
            } catch (e: IllegalArgumentException) {
                throw IllegalStateException("내부 토큰 키 '$kid'가 base64가 아닙니다.")
            }
            check(key.size >= MIN_KEY_BYTES) { "내부 토큰 키 '$kid'는 ${MIN_KEY_BYTES}바이트 이상이어야 합니다." }
            kid to MACVerifier(key)
        }

    init {
        // 키가 없으면 어떤 요청도 통과하지 못한다. 뜨지 않게 해서 설정이 빠진 것을 바로 알린다.
        check(verifiers.isNotEmpty()) { "내부 토큰 키가 없습니다. 환경 변수 INTERNAL_TOKEN_KEYS를 설정하세요." }
    }

    // 확인에 실패하면 UnauthenticatedException을 던진다.
    fun verify(token: String?): AccountId {
        if (token.isNullOrEmpty()) {
            throw UnauthenticatedException("내부 토큰이 없다")
        }
        val jwt = try {
            SignedJWT.parse(token)
        } catch (e: Exception) {
            throw UnauthenticatedException("내부 토큰을 읽을 수 없다")
        }
        // 알고리즘을 토큰이 고르게 두지 않는다.
        if (jwt.header.algorithm != JWSAlgorithm.HS256) {
            throw UnauthenticatedException("서명 알고리즘이 HS256이 아니다")
        }
        val verifier = verifiers[jwt.header.keyID] ?: throw UnauthenticatedException("모르는 키다")
        if (!jwt.verify(verifier)) {
            throw UnauthenticatedException("서명이 맞지 않는다")
        }

        // 여기부터는 서명이 확인된 내용이다.
        val claims = try {
            jwt.jwtClaimsSet
        } catch (e: Exception) {
            throw UnauthenticatedException("내부 토큰의 내용을 읽을 수 없다")
        }
        val expiresAt = claims.expirationTime?.toInstant() ?: throw UnauthenticatedException("만료 시각이 없다")
        if (!expiresAt.plus(CLOCK_SKEW).isAfter(Instant.now(clock))) {
            throw UnauthenticatedException("만료됐다")
        }
        if (claims.issuer != ISSUER) {
            throw UnauthenticatedException("발급자가 게이트웨이가 아니다")
        }
        if (claims.audience != listOf(AUDIENCE)) {
            throw UnauthenticatedException("대상이 auth가 아니다")
        }
        return AccountId.parse(claims.subject) ?: throw UnauthenticatedException("계정 id가 없거나 모양이 틀리다")
    }

    companion object {
        const val HEADER = "X-Internal-Token"
        const val ISSUER = "gateway"
        const val AUDIENCE = "auth"

        // HS256은 256비트 이상의 키를 쓴다.
        private const val MIN_KEY_BYTES = 32

        // 게이트웨이와 이 서버의 시계가 어긋나는 것을 이만큼 봐준다.
        private val CLOCK_SKEW: Duration = Duration.ofSeconds(5)
    }
}
