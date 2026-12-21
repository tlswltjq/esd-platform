package com.esd.auth.domain

import java.util.Locale
import org.springframework.stereotype.Component

// Implement 레이어. 이메일을 저장하고 비교하는 모양으로 바꾼다. 가입과 심사자 계정 생성이 같은 규칙을 쓴다. 로그인은 이메일이 아니라 아이디로 한다.
@Component
class EmailNormalizer {
    // 앞뒤 공백을 떼고 소문자로 바꾼다. 형식은 보지 않는다.
    fun normalize(rawEmail: String): String = rawEmail.trim().lowercase(Locale.ROOT)
}
