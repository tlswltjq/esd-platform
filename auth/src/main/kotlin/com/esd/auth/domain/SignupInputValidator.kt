package com.esd.auth.domain

import org.springframework.stereotype.Component

// Implement 레이어. 가입 입력의 정규화와 형식 검증을 맡는다. DB를 쓰지 않는다.
@Component
class SignupInputValidator(
    private val emailNormalizer: EmailNormalizer,
) {
    // 정규화한 이메일을 돌려준다. 형식이 맞지 않으면 예외를 던진다.
    fun normalizeEmail(rawEmail: String): String {
        val email = emailNormalizer.normalize(rawEmail)
        if (email.length > MAX_EMAIL_LENGTH || !EMAIL_PATTERN.matches(email)) {
            throw InvalidSignupInputException(SignupInputViolation.INVALID_EMAIL)
        }
        return email
    }

    fun validatePassword(rawPassword: String) {
        if (rawPassword.length < MIN_PASSWORD_LENGTH) {
            throw InvalidSignupInputException(SignupInputViolation.PASSWORD_TOO_SHORT)
        }
        if (rawPassword.toByteArray(Charsets.UTF_8).size > MAX_PASSWORD_BYTES) {
            throw InvalidSignupInputException(SignupInputViolation.PASSWORD_TOO_LONG)
        }
    }

    companion object {
        // account.email 컬럼 길이와 같다.
        const val MAX_EMAIL_LENGTH = 254
        // 원본 esd-platform의 가입 규칙(12자 이상)과 같다.
        const val MIN_PASSWORD_LENGTH = 12

        // BCrypt는 입력의 앞 72바이트만 쓴다. 그보다 긴 비밀번호는 받지 않는다.
        const val MAX_PASSWORD_BYTES = 72

        // "무언가@무언가.무언가" 수준만 본다. 실제로 받는 주소인지는 형식으로 알 수 없다.
        private val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
