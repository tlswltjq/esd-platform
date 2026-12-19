package com.esd.gateway.authn

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.Date

// 뒤 서비스 하나에게 보낼 내부 토큰(JWT, HS256)을 만든다. 뒤 서비스마다 이 객체를 하나씩 둔다.
// 평문 헤더로 계정 id를 넘기면 뒤 서비스의 포트에 닿는 누구나 남의 id를 적어 보낼 수 있다.
// 서명하면 키 없이는 만들 수 없다. 키를 서비스마다 다르게 두어, 한 서비스의 키로 다른 서비스를 속일 수 없게 한다.
// 약속의 전체는 README "내부 토큰"에 있다.
class InternalTokenSigner(
    // 받는 서비스의 이름. 받는 쪽은 aud가 자기 이름인지 확인한다.
    private val audience: String,
    private val kid: String,
    base64Key: String,
    private val clock: Clock,
) {
    private val signer: MACSigner

    init {
        require(kid.isNotBlank()) { "'$audience'에게 보낼 내부 토큰의 키 식별자가 비었습니다." }
        val key = try {
            Base64.getDecoder().decode(base64Key)
        } catch (e: IllegalArgumentException) {
            // 키 값은 메시지에 넣지 않는다.
            throw IllegalArgumentException("'$audience'에게 보낼 내부 토큰의 키가 base64가 아닙니다.")
        }
        // HS256은 256비트 이상의 키를 쓴다.
        require(key.size >= MIN_KEY_BYTES) { "'$audience'에게 보낼 내부 토큰의 키는 ${MIN_KEY_BYTES}바이트 이상이어야 합니다." }
        signer = MACSigner(key)
    }

    fun sign(caller: Caller): String {
        val now = Instant.now(clock)
        val claims = JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .audience(audience)
            .subject(caller.accountId)
            .claim(ACCOUNT_TYPE_CLAIM, caller.accountType)
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plus(LIFETIME)))
            .build()
        val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.HS256).keyID(kid).build(), claims)
        jwt.sign(signer)
        return jwt.serialize()
    }

    companion object {
        const val HEADER = "X-Internal-Token"
        const val ISSUER = "gateway"
        const val ACCOUNT_TYPE_CLAIM = "account_type"

        // 요청 하나가 끝나면 쓸모가 없어야 한다. 응답 상한(5초)보다 넉넉하게 둔다.
        val LIFETIME: Duration = Duration.ofSeconds(60)
        private const val MIN_KEY_BYTES = 32
    }
}
