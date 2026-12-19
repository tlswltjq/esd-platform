package com.esd.auth.api

import com.esd.auth.domain.AccountId
import com.nimbusds.jose.JWSAlgorithm
import java.time.Clock
import java.time.Instant
import java.util.Base64
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

// DB도 Spring도 쓰지 않는다.
class InternalTokenVerifierTest {
    private val verifier = InternalTokenVerifier(
        // 쉼표 뒤의 공백은 봐준다.
        InternalTokenProperties("${InternalTokens.KID_1}:${InternalTokens.KEY_1}, ${InternalTokens.KID_2}:${InternalTokens.KEY_2}"),
        Clock.systemUTC(),
    )

    @Test
    @DisplayName("게이트웨이가 서명한 토큰에서 계정 id를 꺼낸다")
    fun acceptsValidToken() {
        assertEquals(AccountId("usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"), verifier.verify(InternalTokens.sign(subject = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")))
    }

    @Test
    @DisplayName("등록한 키 둘 중 어느 것으로 서명해도 받는다 (키를 바꾸는 동안)")
    fun acceptsEitherRegisteredKey() {
        val token = InternalTokens.sign(subject = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", kid = InternalTokens.KID_2, key = InternalTokens.KEY_2)

        assertEquals(AccountId("usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"), verifier.verify(token))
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
        val (header, _, signature) = InternalTokens.sign(subject = "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa").split(".")
        val forgedPayload = InternalTokens.sign(subject = "usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb").split(".")[1]
        // 남의 계정 id가 든 내용에 원래 서명을 붙인다.
        val forged = "$header.$forgedPayload.$signature"

        assertThrows(UnauthenticatedException::class.java) { verifier.verify(forged) }
    }

    @Test
    @DisplayName("다른 키로 서명한 토큰은 거절한다")
    fun rejectsWrongKey() {
        // kid는 등록된 것을 대고, 서명은 다른 키로 한다.
        val token = InternalTokens.sign(kid = InternalTokens.KID_1, key = InternalTokens.KEY_2)

        assertThrows(UnauthenticatedException::class.java) { verifier.verify(token) }
    }

    @Test
    @DisplayName("모르는 kid, kid가 없는 토큰은 거절한다")
    fun rejectsUnknownKid() {
        listOf("no-such-key", null).forEach { kid ->
            val token = InternalTokens.sign(kid = kid)

            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, "kid: $kid")
        }
    }

    @Test
    @DisplayName("서명이 없는 토큰(alg=none)과 HS256이 아닌 토큰은 거절한다")
    fun rejectsOtherAlgorithms() {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val payload = InternalTokens.sign().split(".")[1]
        val unsigned = encoder.encodeToString("""{"alg":"none","kid":"${InternalTokens.KID_1}"}""".toByteArray()) + ".$payload."
        // 등록된 키가 48바이트 이상이어도 HS384 토큰은 받지 않는다.
        val longKeyVerifier = InternalTokenVerifier(InternalTokenProperties("long:${InternalTokens.UNKNOWN_KEY}"), Clock.systemUTC())
        val hs384 = InternalTokens.sign(kid = "long", key = InternalTokens.UNKNOWN_KEY, algorithm = JWSAlgorithm.HS384)

        assertThrows(UnauthenticatedException::class.java) { verifier.verify(unsigned) }
        assertThrows(UnauthenticatedException::class.java) { longKeyVerifier.verify(hs384) }
        // 같은 키로 HS256이면 받는다. 위의 거절이 키 때문이 아님을 확인한다.
        longKeyVerifier.verify(InternalTokens.sign(kid = "long", key = InternalTokens.UNKNOWN_KEY))
    }

    @Test
    @DisplayName("만료된 토큰과 만료 시각이 없는 토큰은 거절한다")
    fun rejectsExpired() {
        val expired = InternalTokens.sign(expiresAt = Instant.now().minusSeconds(30))
        val noExpiry = InternalTokens.sign(expiresAt = null)

        assertThrows(UnauthenticatedException::class.java) { verifier.verify(expired) }
        assertThrows(UnauthenticatedException::class.java) { verifier.verify(noExpiry) }
    }

    @Test
    @DisplayName("대상이 auth가 아니거나 auth 말고 더 있는 토큰은 거절한다")
    fun rejectsWrongAudience() {
        listOf(listOf("order"), emptyList(), listOf("auth", "order")).forEach { audience ->
            val token = InternalTokens.sign(audience = audience)

            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, "aud: $audience")
        }
    }

    @Test
    @DisplayName("발급자가 gateway가 아닌 토큰은 거절한다")
    fun rejectsWrongIssuer() {
        listOf("auth", null).forEach { issuer ->
            val token = InternalTokens.sign(issuer = issuer)

            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, "iss: $issuer")
        }
    }

    @Test
    @DisplayName("계정 id가 없거나 숫자가 아닌 토큰은 거절한다")
    fun rejectsBadSubject() {
        listOf(null, "", "abc", "42", "usr_", "usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa0", "USR_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa").forEach { subject ->
            val token = InternalTokens.sign(subject = subject)

            assertThrows(UnauthenticatedException::class.java, { verifier.verify(token) }, "sub: $subject")
        }
    }

    @Test
    @DisplayName("키가 없거나, 모양이 틀리거나, base64가 아니거나, 32바이트보다 짧으면 만들 수 없다. 메시지에 키 값을 싣지 않는다")
    fun refusesBadKeys() {
        val shortKey = Base64.getEncoder().encodeToString(ByteArray(31) { 1 })
        val notBase64 = "not base64 !!"

        listOf("", " ", ",").forEach { keys ->
            assertThrows(IllegalStateException::class.java, { InternalTokenVerifier(InternalTokenProperties(keys), Clock.systemUTC()) }, "키: '$keys'")
        }
        // 키 식별자 없이 비밀 값만 적은 경우도 포함한다.
        listOf("k:$shortKey", "k:$notBase64", InternalTokens.KEY_1, ":${InternalTokens.KEY_1}").forEach { keys ->
            val e = assertThrows(IllegalStateException::class.java) { InternalTokenVerifier(InternalTokenProperties(keys), Clock.systemUTC()) }
            assertFalse(e.message!!.contains(keys.substringAfter(":")), e.message)
        }
    }
}
