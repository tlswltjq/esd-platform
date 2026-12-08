package com.esd.auth.domain

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder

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
}
