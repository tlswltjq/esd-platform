package com.esd.studio.domain

import java.net.URI
import org.springframework.stereotype.Component

// Implement 레이어. 스토어 페이지의 입력을 검증하고 StorePage로 바꾼다.
@Component
class StorePageValidator {
    // 앞뒤 공백을 떼고 1~200자.
    fun validateTitle(raw: String): String {
        val title = raw.trim()
        if (title.isEmpty() || title.length > MAX_TITLE_LENGTH || title.hasNul()) {
            throw InvalidInputException(InputViolation.INVALID_TITLE)
        }
        return title
    }

    fun validate(input: StorePageInput): StorePage {
        val title = validateTitle(input.title)
        // 소개와 본문은 비워 둘 수 있다. 작성 중인 상태를 저장할 수 있어야 한다. 채워졌는지는 심사를 요청할 때 본다.
        if (input.shortDescription.length > MAX_SHORT_DESCRIPTION_LENGTH || input.shortDescription.hasNul()) {
            throw InvalidInputException(InputViolation.INVALID_SHORT_DESCRIPTION)
        }
        if (input.content.length > MAX_CONTENT_LENGTH || input.content.hasNul()) {
            throw InvalidInputException(InputViolation.INVALID_CONTENT)
        }
        if (input.price < 0) {
            throw InvalidInputException(InputViolation.INVALID_PRICE)
        }
        return StorePage(
            title = title,
            shortDescription = input.shortDescription,
            thumbnailUrl = validateUrl(input.thumbnailUrl),
            videoUrl = validateUrl(input.videoUrl),
            content = input.content,
            price = input.price,
            genres = validateGenres(input.genres),
        )
    }

    // 비어 있으면 null이다. 있으면 http 또는 https 주소여야 한다. 주소에 아이디와 비밀번호를 넣은 모양은 받지 않는다.
    private fun validateUrl(raw: String?): String? {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty()) {
            return null
        }
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            null
        }
        val valid = url.length <= MAX_URL_LENGTH &&
            uri != null &&
            uri.scheme?.lowercase() in ALLOWED_SCHEMES &&
            !uri.host.isNullOrEmpty() &&
            uri.userInfo == null
        if (!valid) {
            throw InvalidInputException(InputViolation.INVALID_URL)
        }
        return url
    }

    // 알려진 코드로, 중복 없이, 최대 3개. 코드 순으로 정렬해 돌려준다.
    private fun validateGenres(raw: List<String>): List<Genre> {
        val genres = raw.map { Genre.parse(it) ?: throw InvalidInputException(InputViolation.INVALID_GENRES) }
        if (genres.size > Genre.MAX_PER_PROJECT || genres.toSet().size != genres.size) {
            throw InvalidInputException(InputViolation.INVALID_GENRES)
        }
        return genres.sortedBy { it.name }
    }

    // NUL 문자는 받지 않는다. 화면이나 다른 시스템에서 문자열이 거기서 잘릴 수 있다.
    private fun String.hasNul(): Boolean = contains('\u0000')

    companion object {
        const val MAX_TITLE_LENGTH = 200
        const val MAX_SHORT_DESCRIPTION_LENGTH = 500
        const val MAX_CONTENT_LENGTH = 100_000
        const val MAX_URL_LENGTH = 1000
        private val ALLOWED_SCHEMES = setOf("http", "https")
    }
}
