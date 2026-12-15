package com.esd.auth.domain

// 가입 입력이 어긴 규칙. 입력값은 담지 않는다.
enum class SignupInputViolation {
    INVALID_LOGIN_ID,
    INVALID_ACCOUNT_TYPE,
    INVALID_EMAIL,
    PASSWORD_TOO_SHORT,
    PASSWORD_TOO_LONG,
}

// 가입 입력이 규칙에 맞지 않는다.
class InvalidSignupInputException(val violation: SignupInputViolation) : RuntimeException(violation.name)

// 이미 쓰이는 로그인 아이디다.
class DuplicateLoginIdException : RuntimeException("DUPLICATE_LOGIN_ID")

// 같은 타입으로 이미 가입된 이메일이다.
class DuplicateEmailException : RuntimeException("DUPLICATE_EMAIL")

// 심사자 계정으로 만들려는 로그인 아이디를 다른 타입의 계정이 이미 쓰고 있다.
class LoginIdTakenByOtherTypeException : RuntimeException("LOGIN_ID_TAKEN_BY_OTHER_TYPE")
