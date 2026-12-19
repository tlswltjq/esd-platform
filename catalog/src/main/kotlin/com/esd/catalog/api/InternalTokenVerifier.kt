package com.esd.catalog.api

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.stereotype.Component

// 내부 토큰(JWT, HS256)을 확인한다. README "서비스가 서비스를 부를 때"의 약속을 따른다.
//   헤더   X-Internal-Token
//   서명   HS256. 토큰의 kid로 키를 고른다
//   iss    호출한 서비스의 이름. 키마다 발급자가 정해져 있고, 키의 발급자와 iss가 같아야 한다
//   aud    "catalog". 다른 서비스에게 간 토큰을 여기서 다시 쓰지 못하게 한다
//   exp    발급 뒤 60초
// catalog는 외부에 노출하지 않는다. gateway가 넘기는 사용자 요청이 없어서 호출자는 서비스뿐이다.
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
            check(parts.size == 3 && parts.none { it.isEmpty() }) {
                "내부 토큰 키는 '발급자:키 식별자:비밀 값' 모양이어야 합니다."
            }
            val (issuer, kid, encoded) = parts
            val secret = try {
                Base64.getDecoder().decode(encoded)
            } catch (e: IllegalArgumentException) {
                throw IllegalStateException("내부 토큰 키 '$kid'가 base64가 아닙니다.")
            }
            check(secret.size >= MIN_KEY_BYTES) { "내부 토큰 키 '$kid'는 ${MIN_KEY_BYTES}바이트 이상이어야 합니다." }
            // 키 식별자 하나에 발급자는 하나다. 겹치면 어느 발급자의 키인지 알 수 없다.
            check(!containsKey(kid)) { "내부 토큰 키 식별자 '$kid'가 겹칩니다." }
            put(kid, IssuerKey(issuer, MACVerifier(secret)))
        }
    }

    init {
        // 키가 없으면 어떤 요청도 통과하지 못한다. 뜨지 않게 해서 설정이 빠진 것을 바로 알린다.
        check(keys.isNotEmpty()) { "내부 토큰 키가 없습니다. 환경 변수 INTERNAL_TOKEN_KEYS를 설정하세요." }
    }

    // 토큰을 확인하고 호출한 서비스를 돌려준다. 실패하면 UnauthenticatedException을 던진다.
    // 여기서는 "누구인가"만 정한다. 그 경로를 써도 되는지는 SecurityConfiguration의 규칙이 본다.
    fun verify(token: String?): ServiceCaller {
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
        // 키의 발급자만 그 이름을 쓸 수 있다. 맞춰 보지 않으면 다른 서비스의 키로 studio라고 적은 토큰이 통과한다.
        if (claims.issuer != key.issuer) {
            throw UnauthenticatedException("발급자가 키의 발급자와 다르다")
        }
        if (claims.audience != listOf(AUDIENCE)) {
            throw UnauthenticatedException("대상이 catalog가 아니다")
        }
        val expiresAt = claims.expirationTime?.toInstant() ?: throw UnauthenticatedException("만료 시각이 없다")
        if (!expiresAt.plus(CLOCK_SKEW).isAfter(Instant.now(clock))) {
            throw UnauthenticatedException("만료됐다")
        }
        return ServiceCaller(key.issuer)
    }

    private class IssuerKey(val issuer: String, val verifier: MACVerifier)

    companion object {
        const val HEADER = "X-Internal-Token"
        const val AUDIENCE = "catalog"

        // HS256은 256비트 이상의 키를 쓴다.
        private const val MIN_KEY_BYTES = 32

        // 호출한 쪽과 이 서버의 시계가 어긋나는 것을 이만큼 봐준다.
        private val CLOCK_SKEW: Duration = Duration.ofSeconds(5)
    }
}

// 내부 토큰에서 읽은 호출 서비스. Security의 principal로 쓴다.
data class ServiceCaller(
    val name: String,
) {
    // Security의 역할 이름. 경로 규칙은 hasRole(ServiceCaller.role("studio"))로 이 값을 본다.
    val role: String get() = role(name)

    companion object {
        fun role(serviceName: String): String = "SERVICE_" + serviceName.uppercase()
    }
}
