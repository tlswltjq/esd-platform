package com.esd.review.api

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.time.Clock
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
// 부르는 쪽은 둘이다.
//   gateway      사용자의 요청을 넘긴다. sub(계정 id)와 account_type(계정 타입)이 있어야 한다.
//   다른 서비스  자기 일로 부른다. sub가 없다.
// 이 코드는 서비스마다 다시 쓴다. 서비스 사이에 코드를 공유하지 않는다.
@Component
@EnableConfigurationProperties(InternalTokenProperties::class)
class InternalTokenVerifier(
    properties: InternalTokenProperties,
    private val clock: Clock,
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

    // 토큰을 확인하고 누가 불렀는지 돌려준다. 실패하면 UnauthenticatedException을 던진다.
    // 여기서는 "누구인가"만 정한다. 그 경로를 써도 되는지는 SecurityConfiguration의 규칙이 본다.
    fun verify(token: String?): InternalCaller {
        val claims = verifiedClaims(token)
        if (claims.issuer != GATEWAY) {
            return ServiceCaller(claims.issuer)
        }
        // 게이트웨이가 넘긴 사용자의 요청이다.
        val accountId = claims.subject?.takeIf { ACCOUNT_ID.matches(it) }
            ?: throw UnauthenticatedException("계정 id가 없거나 모양이 틀리다")
        val accountType = (claims.getClaim(ACCOUNT_TYPE_CLAIM) as? String)?.takeIf { it.isNotEmpty() }
            ?: throw UnauthenticatedException("계정 타입이 없다")
        // 계정 타입이 서비스의 역할 이름과 겹치면 사용자가 서비스 행세를 하게 된다.
        if (accountType.startsWith(ServiceCaller.ROLE_PREFIX)) {
            throw UnauthenticatedException("계정 타입이 서비스의 역할 이름이다")
        }
        return AccountCaller(accountId, accountType)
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
        if (!expiresAt.plus(CLOCK_SKEW).isAfter(Instant.now(clock))) {
            throw UnauthenticatedException("만료됐다")
        }
        return claims
    }

    private class IssuerKey(val issuer: String, val verifier: MACVerifier)

    companion object {
        const val HEADER = "X-Internal-Token"
        const val GATEWAY = "gateway"
        const val AUDIENCE = "review"
        const val ACCOUNT_TYPE_CLAIM = "account_type"

        private val ACCOUNT_ID = Regex("^usr_[0-9a-f]{32}$")

        // HS256은 256비트 이상의 키를 쓴다.
        private const val MIN_KEY_BYTES = 32

        // 부른 쪽과 이 서버의 시계가 어긋나는 것을 이만큼 봐준다.
        private val CLOCK_SKEW: Duration = Duration.ofSeconds(5)
    }
}

// 내부 토큰에서 읽은, 이 요청을 부른 쪽. Security의 principal로 쓴다.
sealed interface InternalCaller {
    // Security에서 이 호출자를 가리키는 역할 이름. 경로 규칙은 hasRole(...)로 이 값을 본다.
    val role: String
}

// 게이트웨이가 넘긴 요청을 보낸 계정.
data class AccountCaller(
    val accountId: String,
    // auth가 정한 계정 타입의 이름(MEMBER, CREATOR, REVIEWER). 그대로 역할로 쓴다.
    val accountType: String,
) : InternalCaller {
    override val role: String get() = accountType
}

// 자기 일로 부른 다른 서비스.
data class ServiceCaller(
    val name: String,
) : InternalCaller {
    // 설정에서는 hasRole(ServiceCaller.role("studio"))처럼 쓴다.
    // 앞에 SERVICE_를 붙여 사용자의 역할(계정 타입)과 이름이 겹치지 않게 한다.
    override val role: String get() = role(name)

    companion object {
        const val ROLE_PREFIX = "SERVICE_"

        fun role(serviceName: String): String = ROLE_PREFIX + serviceName.uppercase()
    }
}
