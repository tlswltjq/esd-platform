package com.esd.store.domain

import org.springframework.stereotype.Component

// Implement 레이어. 검색 조건이 받을 수 있는 값인지 본다. DB를 쓰지 않는다.
@Component
class ProductSearchValidator {
    fun validate(page: Int, size: Int, rawKeyword: String?, rawGenres: List<String>?, rawSort: String): ProductSearch {
        if (page !in 0..MAX_PAGE || size !in 1..MAX_SIZE) {
            throw InvalidPageException()
        }
        return ProductSearch(page, size, keyword(rawKeyword), genres(rawGenres), sort(rawSort))
    }

    // 앞뒤 공백을 지운다. 비어 있으면 조건이 없는 것이다.
    private fun keyword(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.length > MAX_KEYWORD_LENGTH) {
            throw InvalidSearchException()
        }
        return trimmed.ifEmpty { null }
    }

    // 파라미터가 없거나 값이 비었으면(genres=) 조건이 없는 것이다. 모르는 코드나 중복이 있으면 거절한다.
    private fun genres(raw: List<String>?): List<Genre> {
        if (raw == null) {
            return emptyList()
        }
        val genres = raw.map { Genre.parse(it) ?: throw InvalidSearchException() }
        if (genres.distinct().size != genres.size) {
            throw InvalidSearchException()
        }
        return genres
    }

    private fun sort(raw: String): ProductSort = ProductSort.entries.firstOrNull { it.name == raw } ?: throw InvalidSearchException()

    companion object {
        // 다른 서비스의 목록과 같은 범위다.
        const val MAX_PAGE = 10000
        const val MAX_SIZE = 100
        const val MAX_KEYWORD_LENGTH = 100
    }
}
