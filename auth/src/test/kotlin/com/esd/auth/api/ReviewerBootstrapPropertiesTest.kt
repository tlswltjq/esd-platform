package com.esd.auth.api

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class ReviewerBootstrapPropertiesTest {
    @Test
    @DisplayName("셋 다 비어 있으면 설정되지 않은 것이다")
    fun notConfiguredWhenAllBlank() {
        assertFalse(ReviewerBootstrapProperties().isConfigured())
        assertFalse(ReviewerBootstrapProperties(loginId = " ", email = "", password = "").isConfigured())
    }

    @Test
    @DisplayName("셋 다 있으면 설정된 것이다")
    fun configuredWhenAllPresent() {
        assertTrue(ReviewerBootstrapProperties("reviewer", "reviewer@example.com", "password-1234").isConfigured())
    }

    @Test
    @DisplayName("일부만 있으면 예외를 던지고, 메시지에 값을 싣지 않는다")
    fun rejectsPartial() {
        val partials = listOf(
            ReviewerBootstrapProperties(loginId = "reviewer"),
            ReviewerBootstrapProperties(email = "reviewer@example.com", password = "secret-password-1"),
            ReviewerBootstrapProperties(loginId = "reviewer", email = "reviewer@example.com"),
        )
        for (properties in partials) {
            val thrown = assertThrows(IllegalStateException::class.java) { properties.isConfigured() }
            assertFalse(thrown.message!!.contains("secret-password-1"))
            assertFalse(thrown.message!!.contains("reviewer@example.com"))
        }
    }
}
