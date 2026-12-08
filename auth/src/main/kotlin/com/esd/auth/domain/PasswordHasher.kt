package com.esd.auth.domain

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.stereotype.Component

// Implement 레이어. 비밀번호를 BCrypt 해시로 바꾼다.
@Component
class PasswordHasher {
    private val encoder = BCryptPasswordEncoder()

    fun hash(rawPassword: String): String = encoder.encode(rawPassword)!!
}
