package com.esd.studio.domain

import org.springframework.stereotype.Component

// Implement 레이어. 프로젝트를 만들 때의 입력을 검증한다.
@Component
class ProjectInputValidator {
    // 영문, 숫자로 시작하고 영문, 숫자, 점, 밑줄, 하이픈으로 이어지는 1~50자. 대소문자를 구분한다.
    fun validateProductCode(raw: String): String {
        if (!PRODUCT_CODE_PATTERN.matches(raw)) {
            throw InvalidInputException(InputViolation.INVALID_PRODUCT_CODE)
        }
        return raw
    }

    companion object {
        private val PRODUCT_CODE_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,49}$")
    }
}
