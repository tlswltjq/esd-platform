package com.esd.auth.domain

import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class SignupInputValidatorTest {
    private val validator = SignupInputValidator(LoginIdNormalizer(), EmailNormalizer())

    @Test
    @DisplayName("로그인 아이디의 앞뒤 공백을 떼고 소문자로 바꾼다")
    fun normalizesLoginId() {
        assertEquals("user_01", validator.normalizeLoginId("  User_01 "))
    }

    @Test
    @DisplayName("로그인 아이디는 영문 소문자, 숫자, 밑줄로 4~20자만 받는다")
    fun acceptsOnlyWellFormedLoginId() {
        listOf("abcd", "a".repeat(20), "user_01", "0123", "____").forEach {
            assertDoesNotThrow({ validator.normalizeLoginId(it) }, "입력: [$it]")
        }
        listOf("", "   ", "abc", "a".repeat(21), "user-01", "us er", "user@example.com", "한글아이디", "user.01").forEach {
            val e = assertThrows(InvalidSignupInputException::class.java, { validator.normalizeLoginId(it) }, "입력: [$it]")
            assertEquals(SignupInputViolation.INVALID_LOGIN_ID, e.violation)
        }
    }

    @Test
    @DisplayName("가입으로 고를 수 있는 계정 타입은 MEMBER와 CREATOR뿐이다. REVIEWER는 있는 타입이지만 받지 않는다")
    fun parsesOnlyPublicAccountTypes() {
        assertEquals(AccountType.MEMBER, validator.parseType("MEMBER"))
        assertEquals(AccountType.CREATOR, validator.parseType("CREATOR"))
        assertEquals(listOf(AccountType.MEMBER, AccountType.CREATOR), AccountType.entries.filter { it.openToSignup })
        listOf("", "member", " MEMBER", "ADMIN", "REVIEWER", "reviewer", "0").forEach {
            val e = assertThrows(InvalidSignupInputException::class.java, { validator.parseType(it) }, "입력: [$it]")
            assertEquals(SignupInputViolation.INVALID_ACCOUNT_TYPE, e.violation)
        }
    }

    @Test
    @DisplayName("이메일의 앞뒤 공백을 떼고 소문자로 바꾼다")
    fun normalizesEmail() {
        assertEquals("user@example.com", validator.normalizeEmail("  User@Example.COM "))
    }

    @Test
    @DisplayName("형식이 틀린 이메일은 거절한다")
    fun rejectsMalformedEmail() {
        listOf("", "   ", "user", "user@", "@example.com", "user@example", "us er@example.com", "a@b@c.com").forEach {
            assertThrows(InvalidSignupInputException::class.java, { validator.normalizeEmail(it) }, "입력: [$it]")
        }
    }

    @Test
    @DisplayName("254자를 넘는 이메일은 거절한다")
    fun rejectsTooLongEmail() {
        val domain = "@example.com"
        val atLimit = "a".repeat(254 - domain.length) + domain
        val overLimit = "a$atLimit"

        assertEquals(atLimit, validator.normalizeEmail(atLimit))
        assertThrows(InvalidSignupInputException::class.java) { validator.normalizeEmail(overLimit) }
    }

    @Test
    @DisplayName("12자 미만 비밀번호는 거절한다")
    fun rejectsShortPassword() {
        assertThrows(InvalidSignupInputException::class.java) { validator.validatePassword("12345678901") }
        assertDoesNotThrow { validator.validatePassword("123456789012") }
    }

    @Test
    @DisplayName("UTF-8로 72바이트를 넘는 비밀번호는 거절한다")
    fun rejectsPasswordOver72Bytes() {
        assertDoesNotThrow { validator.validatePassword("a".repeat(72)) }
        assertThrows(InvalidSignupInputException::class.java) { validator.validatePassword("a".repeat(73)) }
        // 한글은 한 글자가 3바이트다. 25자는 75바이트라 글자 수는 적어도 넘는다.
        assertDoesNotThrow { validator.validatePassword("가".repeat(24)) }
        assertThrows(InvalidSignupInputException::class.java) { validator.validatePassword("가".repeat(25)) }
    }

    @Test
    @DisplayName("어긴 규칙을 알려 주고, 예외 메시지에 입력값을 넣지 않는다")
    fun reportsViolationWithoutInput() {
        val secret = "s3cret!"
        val e = assertThrows(InvalidSignupInputException::class.java) { validator.validatePassword(secret) }

        assertEquals(SignupInputViolation.PASSWORD_TOO_SHORT, e.violation)
        assertFalse(e.message!!.contains(secret))
    }
}
