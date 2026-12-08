package com.esd.auth.domain

// 가입 입력이 어긴 규칙. 입력값은 담지 않는다.
enum class SignupInputViolation {
    INVALID_EMAIL,
    PASSWORD_TOO_SHORT,
    PASSWORD_TOO_LONG,
}

// 가입 입력이 규칙에 맞지 않는다.
class InvalidSignupInputException(val violation: SignupInputViolation) : RuntimeException(violation.name)

// 이미 가입된 이메일이다.
class DuplicateEmailException : RuntimeException("DUPLICATE_EMAIL")
