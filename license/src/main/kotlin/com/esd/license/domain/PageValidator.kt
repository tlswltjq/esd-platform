package com.esd.license.domain

import org.springframework.stereotype.Component

// Implement 레이어. 목록 조회 조건이 받을 수 있는 범위인지 본다. DB를 쓰지 않는다.
@Component
class PageValidator {
    fun validate(page: Int, size: Int): PageQuery {
        if (page !in 0..MAX_PAGE || size !in 1..MAX_SIZE) {
            throw InvalidPageException()
        }
        return PageQuery(page, size)
    }

    companion object {
        // order, studio, review의 목록과 같은 범위다.
        const val MAX_PAGE = 10000
        const val MAX_SIZE = 100
    }
}
