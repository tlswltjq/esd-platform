package com.esd.catalog.api

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.time.Instant
import java.util.Base64
import java.util.Date

// 테스트에서 호출 서비스 대신 내부 토큰을 만든다. 키는 src/test/resources/config/application.yml의 테스트 키다.
object InternalTokens {
    const val STUDIO_KID_1 = "studio-key-1"
    const val STUDIO_KID_2 = "studio-key-2"
    const val REVIEW_KID = "review-key-1"
    const val STUDIO_KEY_1 = "dGVzdC1rZXktMS10ZXN0LWtleS0xLXRlc3Qta2V5LTE="
    const val STUDIO_KEY_2 = "dGVzdC1rZXktMi10ZXN0LWtleS0yLXRlc3Qta2V5LTI="
    const val REVIEW_KEY = "Y2F0YWxvZy1rZXktY2F0YWxvZy1rZXktY2F0YWxvZy0="

    // 어디에도 등록하지 않은 키. 48바이트라 HS384로도 서명할 수 있다.
    const val UNKNOWN_KEY = "dW5rbm93bi1rZXktdW5rbm93bi1rZXktdW5rbm93bi1rZXktdW5rbm93bi1rZXkt"

    // 기본값은 studio가 catalog를 호출할 때의 토큰이다.
    fun sign(
        issuer: String? = "studio",
        audience: List<String> = listOf("catalog"),
        expiresAt: Instant? = Instant.now().plusSeconds(60),
        kid: String? = STUDIO_KID_1,
        key: String = STUDIO_KEY_1,
        algorithm: JWSAlgorithm = JWSAlgorithm.HS256,
    ): String {
        val claims = JWTClaimsSet.Builder()
            .issuer(issuer)
            .audience(audience)
            .issueTime(Date())
            .expirationTime(expiresAt?.let { Date.from(it) })
            .build()
        val jwt = SignedJWT(JWSHeader.Builder(algorithm).keyID(kid).build(), claims)
        jwt.sign(MACSigner(Base64.getDecoder().decode(key)))
        return jwt.serialize()
    }
}
