package com.esd.review.api

import com.nimbusds.jose.JWSAlgorithm
import java.time.Clock
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

// DB도 Spring도 쓰지 않는다.
class InternalTokenVerifierTest {
    private val verifier = InternalTokenVerifier(InternalTokenProperties(InternalTokens.KEYS), Clock.systemUTC())

    @Test
    @DisplayName("studio가 자기 키로 서명한 토큰에서 서비스 이름을 꺼낸다")
    fun acceptsServiceToken() {
        assertEquals(ServiceCaller("studio"), verifier.verify(InternalTokens.sign()))
    }

    @Test
    @DisplayName("같은 발급자의 키 둘 중 어느 것으로 서명해도 받는다 (키를 바꾸는 동안)")
    fun acceptsEitherKeyOfIssuer() {
        val token = InternalTokens.sign(kid = InternalTokens.STUDIO_KID_2, key = InternalTokens.STUDIO_KEY_2)

        assertEquals(ServiceCaller("studio"), verifier.verify(token))
    }

    @Test
    @DisplayName("다른 서비스의 토큰도 그 서비스의 이름으로 확인된다 (경로를 써도 되는지는 따로 본다)")
    fun identifiesOtherService() {
        val token = InternalTokens.sign(issuer = "catalog", kid = InternalTokens.CATALOG_KID, key = InternalTokens.CATALOG_KEY)

        assertEquals(ServiceCaller("catalog"), verifier.verify(token))
    }

    @Test
    @DisplayName("키의 주인이 아닌 이름을 적은 토큰은 서명이 맞아도 거절한다")
    fun rejectsIssuerOtherThanKeyOwner() {
        val tokens = mapOf(
            "gateway의 키로 studio라고 적음" to
                InternalTokens.sign(issuer = "studio", kid = InternalTokens.GATEWAY_KID, key = InternalTokens.GATEWAY_KEY),
            "catalog의 키로 studio라고 적음" to
                InternalTokens.sign(issuer = "studio", kid = InternalTokens.CATALOG_KID, key = InternalTokens.CATALOG_KEY),
            "studio의 키로 catalog라고 적음" to InternalTokens.sign(issuer = "catalog"),
            "발급자 없음" to InternalTokens.sign(issuer = null),
        )
        tokens.forEach { (case, token) ->
            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, case)
        }
    }

    @Test
    @DisplayName("게이트웨이가 넘긴 토큰에서 계정 id와 계정 타입을 꺼낸다")
    fun acceptsGatewayToken() {
        val caller = verifier.verify(InternalTokens.signAccount())

        assertEquals(AccountCaller("usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", "REVIEWER"), caller)
        assertEquals("REVIEWER", caller.role)
    }

    @Test
    @DisplayName("게이트웨이의 토큰에 계정 id나 계정 타입이 없거나 틀리면 거절한다")
    fun rejectsGatewayTokenWithoutAccount() {
        val tokens = mapOf(
            "계정 id 없음" to InternalTokens.signAccount(subject = null),
            "계정 id 모양" to InternalTokens.signAccount(subject = "someone"),
            "계정 타입 없음" to InternalTokens.signAccount(accountType = null),
            "빈 계정 타입" to InternalTokens.signAccount(accountType = ""),
            "서비스의 역할 이름을 계정 타입으로 적음" to InternalTokens.signAccount(accountType = "SERVICE_STUDIO"),
        )
        tokens.forEach { (case, token) ->
            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, case)
        }
    }

    @Test
    @DisplayName("토큰이 없거나 JWT가 아니면 거절한다")
    fun rejectsMissingOrMalformed() {
        listOf(null, "", "1", "not-a-jwt", "a.b.c").forEach { token ->
            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, "토큰: $token")
        }
    }

    @Test
    @DisplayName("서명, 만료, 대상, 키, 알고리즘 중 하나라도 틀리면 거절한다")
    fun rejectsInvalidTokens() {
        val tokens = mapOf(
            "다른 키로 서명" to InternalTokens.sign(kid = InternalTokens.STUDIO_KID_1, key = InternalTokens.STUDIO_KEY_2),
            "모르는 키 식별자" to InternalTokens.sign(kid = "no-such-key"),
            "키 식별자 없음" to InternalTokens.sign(kid = null),
            "만료" to InternalTokens.sign(expiresAt = Instant.now().minusSeconds(30)),
            "만료 시각 없음" to InternalTokens.sign(expiresAt = null),
            "다른 서비스에게 간 토큰" to InternalTokens.sign(audience = listOf("studio")),
            "대상이 여럿" to InternalTokens.sign(audience = listOf("review", "studio")),
            "대상 없음" to InternalTokens.sign(audience = emptyList()),
            "HS384로 서명" to InternalTokens.sign(key = InternalTokens.UNKNOWN_KEY, algorithm = JWSAlgorithm.HS384),
        )
        tokens.forEach { (case, token) ->
            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, case)
        }
    }

    @Test
    @DisplayName("키 설정이 없거나 모양이 틀리면 만들 때 실패하고, 메시지에 비밀 값을 싣지 않는다")
    fun rejectsBadKeyConfiguration() {
        val secret = InternalTokens.STUDIO_KEY_1
        val configurations = listOf(
            "",
            secret,
            "studio:k1:not-base64!",
            "studio:k1:c2hvcnQ=",
            "a:b:c:$secret",
            ":k1:$secret",
            "studio:k1:$secret,catalog:k1:${InternalTokens.CATALOG_KEY}",
        )
        configurations.forEach { keys ->
            val thrown = assertThrows(IllegalStateException::class.java, { InternalTokenVerifier(InternalTokenProperties(keys), Clock.systemUTC()) }, keys)
            assertFalse(thrown.message!!.contains(secret), keys)
        }
    }
}
