package com.esd.auth.domain

// 로그인에 실패했다. 이메일이 없는지 비밀번호가 틀렸는지는 담지 않는다.
class LoginFailedException : RuntimeException("LOGIN_FAILED")
