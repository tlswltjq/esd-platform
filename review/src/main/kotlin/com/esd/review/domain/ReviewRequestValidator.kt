package com.esd.review.domain

import java.time.Instant
import java.time.format.DateTimeParseException
import org.springframework.stereotype.Component

// Implement 레이어. studio가 발행한 심사 요청이 저장할 수 있는 모양인지 본다. DB를 쓰지 않는다.
// 내용의 규칙(제목 길이, 장르 등)은 studio가 이미 확인했다. 여기서는 review가 열쇠로 쓰는 값만 본다.
@Component
class ReviewRequestValidator {
    // 확인한 심사 요청을 돌려준다. 받을 수 없는 요청이면 null이다.
    //   값이 빠졌다(null), 심사 요청 id나 요청 시각을 읽을 수 없다, 스냅샷의 id나 값이 규칙에 맞지 않는다.
    fun validate(rawReviewRequestId: String?, rawRequestedAt: String?, snapshot: ReviewSnapshot?): ReviewRequest? {
        val reviewId = rawReviewRequestId?.let { ReviewId.parse(it) } ?: return null
        val requestedAt = rawRequestedAt?.let { parseInstant(it) } ?: return null
        if (snapshot == null) {
            return null
        }
        val valid = PROJECT_ID.matches(snapshot.projectId) &&
            ACCOUNT_ID.matches(snapshot.ownerId) &&
            snapshot.contentVersion >= 1 &&
            snapshot.productCode.length in 1..MAX_PRODUCT_CODE_LENGTH &&
            snapshot.title.length in 1..MAX_TITLE_LENGTH
        return if (valid) ReviewRequest(reviewId, requestedAt, snapshot) else null
    }

    private fun parseInstant(raw: String): Instant? = try {
        Instant.parse(raw)
    } catch (e: DateTimeParseException) {
        null
    }

    companion object {
        private val PROJECT_ID = Regex("^prj_[0-9a-f]{32}$")
        private val ACCOUNT_ID = Regex("^usr_[0-9a-f]{32}$")

        // review 테이블의 컬럼 길이와 같다. studio의 규칙과도 같다.
        const val MAX_PRODUCT_CODE_LENGTH = 50
        const val MAX_TITLE_LENGTH = 200
    }
}
