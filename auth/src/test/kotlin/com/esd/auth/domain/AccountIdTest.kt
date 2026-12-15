package com.esd.auth.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class AccountIdTest {
    @Test
    @DisplayName("새 id는 usr_ 뒤에 16진수 32자가 붙은 36자이고, 만들 때마다 다르다")
    fun generatesPrefixedRandomId() {
        val id = AccountId.generate()

        assertTrue(Regex("^usr_[0-9a-f]{32}$").matches(id.value), id.value)
        assertEquals(36, id.value.length)
        assertNotEquals(id, AccountId.generate())
    }

    @Test
    @DisplayName("만든 id는 다시 읽을 수 있고, 모양이 다른 값은 읽지 않는다")
    fun parsesOnlyItsOwnShape() {
        val id = AccountId.generate()

        assertEquals(id, AccountId.parse(id.value))
        listOf(null, "", "42", "usr_", id.value + "0", id.value.uppercase(), " ${id.value}").forEach { raw ->
            assertNull(AccountId.parse(raw), "입력: $raw")
        }
    }
}
