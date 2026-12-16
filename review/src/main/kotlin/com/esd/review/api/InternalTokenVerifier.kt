package com.esd.review.api

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.time.Duration
import java.time.Instant
import java.util.Base64
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component

// 내부 토큰(JWT, HS256)을 확인한다. README "내부 토큰"과 "서비스가 서비스를 부를 때"의 약속을 따른다.
//   헤더   X-Internal-Token
//   서명   HS256. 토큰의 kid로 키를 고른다
//   iss    부른 쪽의 이름. 키마다 주인(발급자)이 정해져 있고, 키의 주인과 iss가 같아야 한다
//   aud    "review". 다른 서비스에게 간 토큰을 여기서 다시 쓰지 못하게 한다
//   exp    발급 뒤 60초
// 지금은 서비스가 부른 토큰만 받는다. 게이트웨이가 넘긴 사용자의 토큰은 심사자용 API와 함께 더한다.
// 이 코드는 서비스마다 다시 쓴다. 서비스 사이에 코드를 공유하지 않는다.
@Component
@EnableConfigurationProperties(InternalTokenProperties::class)
class InternalTokenVerifier(
    properties: InternalTokenProperties,
) {
    private val keys: Map<String, IssuerKey> = buildMap {
        properties.keys.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { entry ->
            val parts = entry.split(":")
            // 키 값은 메시지에 넣지 않는다.
            check(parts.size in 2..3 && parts.none { it.isEmpty() }) {
                "내부 토큰 키는 '발급자:키 식별자:비밀 값' 또는 '키 식별자:비밀 값' 모양이어야 합니다."
            }
            val issuer = if (parts.size == 3) parts[0] else GATEWAY
            val kid = parts[parts.size - 2]
            val secret = try {
                Base64.getDecoder().decode(parts.last())
            } catch (e: IllegalArgumentException) {
                throw IllegalStateException("내부 토큰 키 '$kid'가 base64가 아닙니다.")
            }
            check(secret.size >= MIN_KEY_BYTES) { "내부 토큰 키 '$kid'는 ${MIN_KEY_BYTES}바이트 이상이어야 합니다." }
            // 키 식별자 하나에 주인은 하나다. 겹치면 어느 발급자의 키인지 알 수 없다.
            check(!containsKey(kid)) { "내부 토큰 키 식별자 '$kid'가 겹칩니다." }
            put(kid, IssuerKey(issuer, MACVerifier(secret)))
        }
    }

    init {
        // 키가 없으면 어떤 요청도 통과하지 못한다. 뜨지 않게 해서 설정이 빠진 것을 바로 알린다.
        check(keys.isNotEmpty()) { "내부 토큰 키가 없습니다. 환경 변수 INTERNAL_TOKEN_KEYS를 설정하세요." }
    }

    // 다른 서비스가 부른 토큰을 확인하고 그 서비스의 이름을 돌려준다. 실패하면 UnauthenticatedException을 던진다.
    // 게이트웨이의 토큰은 받지 않는다. 사용자의 요청으로 서비스용 경로(/internal/)를 부를 수 없다.
    fun verifyService(token: String?): ServiceCaller {
        val claims = verifiedClaims(token)
        if (claims.issuer == GATEWAY) {
            throw UnauthenticatedException("서비스가 부른 토큰이 아니다")
        }
        return ServiceCaller(claims.issuer)
    }

    // 서명, 키의 주인, 대상, 만료를 확인한 내용을 돌려준다.
    private fun verifiedClaims(token: String?): JWTClaimsSet {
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
        val key = keys[jwt.header.keyID] ?: throw UnauthenticatedException("모르는 키다")
        if (!jwt.verify(key.verifier)) {
            throw UnauthenticatedException("서명이 맞지 않는다")
        }

        // 여기부터는 서명이 확인된 내용이다.
        val claims = try {
            jwt.jwtClaimsSet
        } catch (e: Exception) {
            throw UnauthenticatedException("내부 토큰의 내용을 읽을 수 없다")
        }
        // 키의 주인만 그 이름을 쓸 수 있다. 맞춰 보지 않으면 gateway의 키로 studio라고 적은 토큰이 통과한다.
        if (claims.issuer != key.issuer) {
            throw UnauthenticatedException("발급자가 키의 주인과 다르다")
        }
        if (claims.audience != listOf(AUDIENCE)) {
            throw UnauthenticatedException("대상이 review가 아니다")
        }
        val expiresAt = claims.expirationTime?.toInstant() ?: throw UnauthenticatedException("만료 시각이 없다")
        if (!expiresAt.plus(CLOCK_SKEW).isAfter(Instant.now())) {
            throw UnauthenticatedException("만료됐다")
        }
        return claims
    }

    private class IssuerKey(val issuer: String, val verifier: MACVerifier)

    companion object {
        const val HEADER = "X-Internal-Token"
        const val GATEWAY = "gateway"
        const val AUDIENCE = "review"

        // HS256은 256비트 이상의 키를 쓴다.
        private const val MIN_KEY_BYTES = 32

        // 부른 쪽과 이 서버의 시계가 어긋나는 것을 이만큼 봐준다.
        private val CLOCK_SKEW: Duration = Duration.ofSeconds(5)
    }
}

// 내부 토큰에서 읽은, 이 요청을 보낸 서비스.
data class ServiceCaller(
    val name: String,
) {
    // Security에서 이 서비스를 가리키는 역할 이름. 설정에서는 hasRole(ServiceCaller.role("studio"))처럼 쓴다.
    // 앞에 SERVICE_를 붙여, 나중에 더할 사용자의 역할(계정 타입)과 이름이 겹치지 않게 한다.
    val role: String get() = role(name)

    companion object {
        fun role(serviceName: String): String = "SERVICE_" + serviceName.uppercase()
    }
}
