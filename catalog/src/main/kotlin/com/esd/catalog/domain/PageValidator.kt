package com.esd.catalog.domain

import org.springframework.stereotype.Component

// Implement 레이어. 목록 조회 조건이 받을 수 있는 범위인지 본다. DB를 쓰지 않는다.
@Component
class PageValidator {
    // after는 앞 페이지의 마지막 상품 코드다. 없거나 비어 있으면 처음부터 읽는다.
    // 상품 코드보다 긴 after나 범위를 벗어난 size는 InvalidPageException이다.
    fun validate(after: String?, size: Int): PageQuery {
        if (size !in 1..MAX_SIZE || (after != null && after.length > MAX_AFTER_LENGTH)) {
            throw InvalidPageException()
        }
        return PageQuery(after.orEmpty(), size)
    }

    companion object {
        const val MAX_SIZE = 100

        // 상품 코드의 최대 길이.
        const val MAX_AFTER_LENGTH = 50
    }
}
