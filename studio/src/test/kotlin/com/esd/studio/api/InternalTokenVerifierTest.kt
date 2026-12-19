package com.esd.studio.api

import com.esd.studio.domain.AccountId
import com.nimbusds.jose.JWSAlgorithm
import java.time.Clock
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

// DB도 Spring도 쓰지 않는다.
class InternalTokenVerifierTest {
    private val verifier = InternalTokenVerifier(InternalTokenProperties(InternalTokens.KEYS), Clock.systemUTC())
    private val subject = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

    @Test
    @DisplayName("게이트웨이가 서명한 토큰에서 계정 id와 계정 타입을 꺼낸다")
    fun acceptsValidToken() {
        val caller = verifier.verify(InternalTokens.sign(subject = subject, accountType = "MEMBER"))

        assertEquals(AccountCaller(AccountId(subject), "MEMBER"), caller)
        assertEquals("MEMBER", caller.role)
    }

    @Test
    @DisplayName("다른 서비스가 자기 키로 서명한 토큰에서 서비스 이름을 꺼낸다")
    fun acceptsServiceToken() {
        val caller = verifier.verify(InternalTokens.signService())

        assertEquals(ServiceCaller("review"), caller)
        assertEquals("SERVICE_REVIEW", caller.role)
    }

    @Test
    @DisplayName("키의 주인이 아닌 이름을 적은 토큰은 서명이 맞아도 거절한다")
    fun rejectsIssuerOtherThanKeyOwner() {
        val tokens = mapOf(
            "gateway의 키로 review라고 적음" to InternalTokens.signService(kid = InternalTokens.KID_1, key = InternalTokens.KEY_1),
            "catalog의 키로 review라고 적음" to
                InternalTokens.signService(kid = InternalTokens.CATALOG_KID, key = InternalTokens.CATALOG_KEY),
            "review의 키로 gateway라고 적음" to
                InternalTokens.sign(subject = subject, kid = InternalTokens.REVIEW_KID, key = InternalTokens.REVIEW_KEY),
            "서비스의 역할 이름을 계정 타입으로 적음" to InternalTokens.sign(subject = subject, accountType = "SERVICE_REVIEW"),
        )
        tokens.forEach { (name, token) ->
            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, name)
        }
    }

    @Test
    @DisplayName("등록한 키 둘 중 어느 것으로 서명해도 받는다 (키를 바꾸는 동안)")
    fun acceptsEitherRegisteredKey() {
        val token = InternalTokens.sign(subject = subject, kid = InternalTokens.KID_2, key = InternalTokens.KEY_2)

        assertEquals(AccountCaller(AccountId(subject), "CREATOR"), verifier.verify(token))
    }

    @Test
    @DisplayName("토큰이 없거나 JWT가 아니면 거절한다")
    fun rejectsMissingOrMalformed() {
        listOf(null, "", "1", "not-a-jwt", "a.b.c").forEach { token ->
            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, "토큰: $token")
        }
    }

    @Test
    @DisplayName("내용을 바꾼 토큰은 거절한다")
    fun rejectsTamperedPayload() {
        val (header, _, signature) = InternalTokens.sign(accountType = "MEMBER").split(".")
        // 창작자라고 적은 내용에 원래 서명을 붙인다.
        val forgedPayload = InternalTokens.sign(accountType = "CREATOR").split(".")[1]

        assertThrows(UnauthenticatedException::class.java) { verifier.verify("$header.$forgedPayload.$signature") }
    }

    @Test
    @DisplayName("서명, 만료, 발급자, 대상, 키, 알고리즘 중 하나라도 틀리면 거절한다")
    fun rejectsInvalidTokens() {
        val tokens = mapOf(
            "다른 키로 서명" to InternalTokens.sign(kid = InternalTokens.KID_1, key = InternalTokens.KEY_2),
            "모르는 키 식별자" to InternalTokens.sign(kid = "no-such-key"),
            "키 식별자 없음" to InternalTokens.sign(kid = null),
            "만료" to InternalTokens.sign(expiresAt = Instant.now().minusSeconds(30)),
            "만료 시각 없음" to InternalTokens.sign(expiresAt = null),
            "다른 발급자" to InternalTokens.sign(issuer = "someone-else"),
            // auth에게 간 토큰을 studio에서 다시 쓰지 못한다.
            "다른 서비스에게 간 토큰" to InternalTokens.sign(audience = listOf("auth")),
            "대상이 여럿" to InternalTokens.sign(audience = listOf("studio", "auth")),
            "HS384" to InternalTokens.sign(kid = "unknown", key = InternalTokens.UNKNOWN_KEY, algorithm = JWSAlgorithm.HS384),
        )

        tokens.forEach { (name, token) ->
            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, name)
        }
    }

    @Test
    @DisplayName("계정 id나 계정 타입이 없거나 모양이 틀리면 거절한다")
    fun rejectsMissingIdentity() {
        val tokens = mapOf(
            "계정 id 없음" to InternalTokens.sign(subject = null),
            "숫자 id" to InternalTokens.sign(subject = "1"),
            "계정 타입 없음" to InternalTokens.sign(accountType = null),
            "빈 계정 타입" to InternalTokens.sign(accountType = ""),
        )

        tokens.forEach { (name, token) ->
            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, name)
        }
    }

    @Test
    @DisplayName("키가 없거나 모양이 틀리면 만들 때 실패한다")
    fun failsFastOnBadKeys() {
        listOf("", "no-colon", ":${InternalTokens.KEY_1}", "kid:not base64!", "kid:c2hvcnQ=").forEach { keys ->
            assertThrows(IllegalStateException::class.java, { InternalTokenVerifier(InternalTokenProperties(keys), Clock.systemUTC()) }, "키: $keys")
        }
    }
}
