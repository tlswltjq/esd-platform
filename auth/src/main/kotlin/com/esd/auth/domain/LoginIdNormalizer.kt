package com.esd.auth.domain

import java.util.Locale
import org.springframework.stereotype.Component

// Implement 레이어. 로그인 아이디를 저장하고 비교하는 모양으로 바꾼다. 가입과 로그인이 같은 규칙을 쓴다.
@Component
class LoginIdNormalizer {
    // 앞뒤 공백을 떼고 소문자로 바꾼다. 형식은 보지 않는다.
    fun normalize(rawLoginId: String): String = rawLoginId.trim().lowercase(Locale.ROOT)
}
