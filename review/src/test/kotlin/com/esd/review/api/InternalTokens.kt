package com.esd.review.api

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.time.Instant
import java.util.Base64
import java.util.Date

// 테스트에서 부르는 서비스 대신 내부 토큰을 만든다. 키는 src/test/resources/config/application.yml의 테스트 키다.
object InternalTokens {
    const val STUDIO_KID_1 = "studio-key-1"
    const val STUDIO_KID_2 = "studio-key-2"
    const val CATALOG_KID = "catalog-key-1"
    const val GATEWAY_KID = "gateway-key-1"
    const val STUDIO_KEY_1 = "dGVzdC1rZXktMS10ZXN0LWtleS0xLXRlc3Qta2V5LTE="
    const val STUDIO_KEY_2 = "dGVzdC1rZXktMi10ZXN0LWtleS0yLXRlc3Qta2V5LTI="
    const val CATALOG_KEY = "Y2F0YWxvZy1rZXktY2F0YWxvZy1rZXktY2F0YWxvZy0="
    const val GATEWAY_KEY = "Z2F0ZXdheS1rZXktZ2F0ZXdheS1rZXktZ2F0ZXdheS0="

    // 어디에도 등록하지 않은 키. 48바이트라 HS384로도 서명할 수 있다.
    const val UNKNOWN_KEY = "dW5rbm93bi1rZXktdW5rbm93bi1rZXktdW5rbm93bi1rZXktdW5rbm93bi1rZXkt"

    // application.yml의 테스트 키 설정과 같은 값.
    const val KEYS = "studio:$STUDIO_KID_1:$STUDIO_KEY_1, studio:$STUDIO_KID_2:$STUDIO_KEY_2, " +
        "catalog:$CATALOG_KID:$CATALOG_KEY, $GATEWAY_KID:$GATEWAY_KEY"

    // 기본값은 studio가 review를 부를 때의 토큰이다.
    fun sign(
        issuer: String? = "studio",
        audience: List<String> = listOf("review"),
        expiresAt: Instant? = Instant.now().plusSeconds(60),
        kid: String? = STUDIO_KID_1,
        key: String = STUDIO_KEY_1,
        algorithm: JWSAlgorithm = JWSAlgorithm.HS256,
        subject: String? = null,
        accountType: String? = null,
    ): String {
        val claims = JWTClaimsSet.Builder()
            .subject(subject)
            .issuer(issuer)
            .audience(audience)
            .issueTime(Date())
            .expirationTime(expiresAt?.let { Date.from(it) })
            .claim("account_type", accountType)
            .build()
        val jwt = SignedJWT(JWSHeader.Builder(algorithm).keyID(kid).build(), claims)
        jwt.sign(MACSigner(Base64.getDecoder().decode(key)))
        return jwt.serialize()
    }

    // 게이트웨이가 사용자의 요청을 넘길 때의 토큰.
    fun signAccount(
        accountType: String? = "REVIEWER",
        subject: String? = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
    ): String = sign(issuer = "gateway", kid = GATEWAY_KID, key = GATEWAY_KEY, subject = subject, accountType = accountType)
}
