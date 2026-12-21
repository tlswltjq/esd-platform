package com.esd.e2e

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.time.Instant
import java.util.Base64
import java.util.Date

// gateway 대신 내부 토큰을 만든다. 이 테스트는 gateway와 auth를 띄우지 않는다.
class Tokens(
    private val audience: String,
    private val kid: String,
    private val key: String,
) {
    // 그 계정(MEMBER)의 요청으로 서명한다.
    fun sign(accountId: String): String {
        val claims = JWTClaimsSet.Builder()
            .subject(accountId)
            .issuer("gateway")
            .audience(audience)
            .claim("account_type", "MEMBER")
            .issueTime(Date())
            .expirationTime(Date.from(Instant.now().plusSeconds(60)))
            .build()
        val jwt = SignedJWT(JWSHeader.Builder(JWSAlgorithm.HS256).keyID(kid).build(), claims)
        jwt.sign(MACSigner(Base64.getDecoder().decode(key)))
        return jwt.serialize()
    }
}
