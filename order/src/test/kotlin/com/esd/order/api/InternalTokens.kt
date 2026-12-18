package com.esd.order.api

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

    // 다른 서비스의 키 둘. 키의 주인을 확인하는 테스트에 쓴다.
    const val STORE_KID = "store-key-1"
    const val STORE_KEY = "c3RvcmUta2V5LXN0b3JlLWtleS1zdG9yZS1rZXktMzI="
    const val CATALOG_KID = "catalog-key-1"
    const val CATALOG_KEY = "Y2F0YWxvZy1rZXktY2F0YWxvZy1rZXktY2F0YWxvZy0="

    // payment의 키. 결제용 내부 API(/internal/orders/...)를 호출한다.
    const val PAYMENT_KID = "payment-key-1"
    const val PAYMENT_KEY = "cGF5bWVudC1rZXktcGF5bWVudC1rZXktcGF5bWVudC0="

    // application.yml의 테스트 키 설정과 같은 값.
    const val KEYS = "$KID_1:$KEY_1, $KID_2:$KEY_2, store:$STORE_KID:$STORE_KEY, catalog:$CATALOG_KID:$CATALOG_KEY, " +
        "payment:$PAYMENT_KID:$PAYMENT_KEY"

    fun signPayment(): String = signService(issuer = "payment", kid = PAYMENT_KID, key = PAYMENT_KEY)

    // 다른 서비스가 order를 부를 때의 토큰. 계정 id와 계정 타입이 없다.
    fun signService(issuer: String = "store", kid: String = STORE_KID, key: String = STORE_KEY): String =
        sign(subject = null, accountType = null, issuer = issuer, kid = kid, key = key)

    // 어디에도 등록하지 않은 키. 48바이트라 HS384로도 서명할 수 있다.
    const val UNKNOWN_KEY = "dW5rbm93bi1rZXktdW5rbm93bi1rZXktdW5rbm93bi1rZXktdW5rbm93bi1rZXkt"

    fun sign(
        subject: String? = "usr_00000000000000000000000000000001",
        accountType: String? = "MEMBER",
        issuer: String? = "gateway",
        audience: List<String> = listOf("order"),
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
