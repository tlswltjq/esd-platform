package com.esd.auth.domain

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component

// Implement 레이어. 비밀번호를 BCrypt 해시로 바꾸고, 해시와 맞춰 본다.
@Component
class PasswordHasher internal constructor(
    private val encoder: PasswordEncoder,
) {
    @Autowired
    constructor() : this(BCryptPasswordEncoder())

    // 계정이 없을 때 대신 맞춰 볼 해시. 어떤 비밀번호와도 맞지 않는 것으로 다룬다.
    private val dummyHash: String = encoder.encode("no-such-account")!!

    fun hash(rawPassword: String): String = encoder.encode(rawPassword)!!

    // passwordHash가 null이면 계정이 없다는 뜻이다. 그때도 BCrypt 검증을 한 번 돌린다.
    // 건너뛰면 응답이 눈에 띄게 빨라져, 응답 시간으로 가입 여부를 알아낼 수 있다.
    fun matches(rawPassword: String, passwordHash: String?): Boolean {
        // 가입 규칙상 있을 수 없는 비밀번호는 맞을 수 없다. BCrypt가 받지 않는 길이일 수 있어 고정 값으로 바꿔 돌린다.
        val acceptable = rawPassword.isNotEmpty() &&
            rawPassword.toByteArray(Charsets.UTF_8).size <= SignupInputValidator.MAX_PASSWORD_BYTES
        val candidate = if (acceptable) rawPassword else "unacceptable-password"

        val matched = encoder.matches(candidate, passwordHash ?: dummyHash)

        return matched && acceptable && passwordHash != null
    }
}
