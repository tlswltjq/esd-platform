package com.esd.studio.api

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.time.Instant
import java.util.Base64
import java.util.Date

// 테스트에서 게이트웨이 대신 내부 토큰을 만든다. 키는 src/test/resources/config/application.yml의 테스트 키다.
object InternalTokens {
    const val KID_1 = "test-key-1"
    const val KID_2 = "test-key-2"
    const val KEY_1 = "dGVzdC1rZXktMS10ZXN0LWtleS0xLXRlc3Qta2V5LTE="
    const val KEY_2 = "dGVzdC1rZXktMi10ZXN0LWtleS0yLXRlc3Qta2V5LTI="

    // 어디에도 등록하지 않은 키. 48바이트라 HS384로도 서명할 수 있다.
    const val UNKNOWN_KEY = "dW5rbm93bi1rZXktdW5rbm93bi1rZXktdW5rbm93bi1rZXktdW5rbm93bi1rZXkt"

    fun sign(
        subject: String? = "usr_00000000000000000000000000000001",
        accountType: String? = "CREATOR",
        issuer: String? = "gateway",
        audience: List<String> = listOf("studio"),
        expiresAt: Instant? = Instant.now().plusSeconds(60),
        kid: String? = KID_1,
        key: String = KEY_1,
        algorithm: JWSAlgorithm = JWSAlgorithm.HS256,
    ): String {
        val claims = JWTClaimsSet.Builder()
            .subject(subject)
            .issuer(issuer)
            .audience(audience)
            .claim("account_type", accountType)
            .issueTime(Date())
            .expirationTime(expiresAt?.let { Date.from(it) })
            .build()
        val jwt = SignedJWT(JWSHeader.Builder(algorithm).keyID(kid).build(), claims)
        jwt.sign(MACSigner(Base64.getDecoder().decode(key)))
        return jwt.serialize()
    }
}
