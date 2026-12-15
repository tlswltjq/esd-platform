package com.esd.studio.domain

import org.springframework.stereotype.Component

// Implement 레이어. 프로젝트를 만들 때와 목록을 읽을 때의 입력을 검증한다.
@Component
class ProjectInputValidator {
    // 영문, 숫자로 시작하고 영문, 숫자, 점, 밑줄, 하이픈으로 이어지는 1~50자. 대소문자를 구분한다.
    fun validateProductCode(raw: String): String {
        if (!PRODUCT_CODE_PATTERN.matches(raw)) {
            throw InvalidInputException(InputViolation.INVALID_PRODUCT_CODE)
        }
        return raw
    }

    fun validatePage(page: Int, size: Int): PageQuery {
        if (page !in 0..MAX_PAGE || size !in 1..MAX_PAGE_SIZE) {
            throw InvalidInputException(InputViolation.INVALID_PAGE)
        }
        return PageQuery(page, size)
    }

    companion object {
        private val PRODUCT_CODE_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,49}$")
        const val MAX_PAGE_SIZE = 100

        // 건너뛰는 행 수(page * size)가 Int를 넘지 않게 막는다.
        const val MAX_PAGE = 10_000
    }
}
