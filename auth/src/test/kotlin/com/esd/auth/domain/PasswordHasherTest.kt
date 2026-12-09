package com.esd.auth.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder

class PasswordHasherTest {
    private val hasher = PasswordHasher()

    @Test
    @DisplayName("해시는 평문을 담지 않고, 평문과 맞춰 보면 일치한다")
    fun hashesPassword() {
        val raw = "correct-horse-battery"

        val hash = hasher.hash(raw)

        assertFalse(hash.contains(raw))
        assertTrue(hash.startsWith("\$2"))
        assertTrue(BCryptPasswordEncoder().matches(raw, hash))
        assertFalse(BCryptPasswordEncoder().matches("wrong-password", hash))
    }

    @Test
    @DisplayName("같은 비밀번호도 해시할 때마다 값이 다르다")
    fun usesRandomSalt() {
        assertNotEquals(hasher.hash("same-password"), hasher.hash("same-password"))
    }

    @Test
    @DisplayName("맞는 비밀번호만 해시와 일치한다")
    fun matchesOnlyCorrectPassword() {
        val hash = hasher.hash("correct-horse-battery")

        assertTrue(hasher.matches("correct-horse-battery", hash))
        assertFalse(hasher.matches("wrong-password", hash))
    }

    @Test
    @DisplayName("해시가 없으면(없는 계정) 어떤 비밀번호도 일치하지 않는다")
    fun neverMatchesWithoutHash() {
        assertFalse(hasher.matches("correct-horse-battery", null))
        // 가짜 해시를 만든 비밀번호를 넣어도 일치하지 않는다.
        assertFalse(hasher.matches("no-such-account", null))
    }

    @Test
    @DisplayName("해시가 없어도 BCrypt 검증을 한 번 돌린다")
    fun verifiesEvenWithoutHash() {
        val encoder = CountingEncoder()
        val counting = PasswordHasher(encoder)

        counting.matches("some-password", null)

        assertEquals(1, encoder.matchCalls)
        // 진짜 BCrypt 해시와 맞춰 봤다. 계정이 있을 때와 같은 양의 일을 한다.
        assertTrue(encoder.lastEncoded!!.startsWith("\$2"))
    }

    @Test
    @DisplayName("빈 비밀번호와 72바이트를 넘는 비밀번호는 일치하지 않고, 그때도 검증을 한 번 돌린다")
    fun rejectsUnacceptablePasswordButStillVerifies() {
        val encoder = CountingEncoder()
        val counting = PasswordHasher(encoder)
        val hash = counting.hash("correct-horse-battery")

        assertFalse(counting.matches("", hash))
        assertFalse(counting.matches("a".repeat(73), hash))

        assertEquals(2, encoder.matchCalls)
    }

    // 진짜 BCrypt에 넘기면서 matches가 몇 번, 어떤 해시로 불렸는지 센다.
    private class CountingEncoder : PasswordEncoder {
        private val delegate = BCryptPasswordEncoder()
        var matchCalls = 0
        var lastEncoded: String? = null

        override fun encode(rawPassword: CharSequence?): String? = delegate.encode(rawPassword)

        override fun matches(rawPassword: CharSequence?, encodedPassword: String?): Boolean {
            matchCalls++
            lastEncoded = encodedPassword
            return delegate.matches(rawPassword, encodedPassword)
        }
    }
}
