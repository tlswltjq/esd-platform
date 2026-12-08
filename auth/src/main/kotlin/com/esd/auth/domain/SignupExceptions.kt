package com.esd.auth.domain

// 가입 입력이 규칙에 맞지 않는다. 메시지에는 입력값을 넣지 않는다.
class InvalidSignupInputException(val reason: String) : RuntimeException(reason)

// 이미 가입된 이메일이다.
class DuplicateEmailException : RuntimeException("이미 가입된 이메일입니다.")
