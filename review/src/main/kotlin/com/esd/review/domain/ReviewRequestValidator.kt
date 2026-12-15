package com.esd.review.domain

import org.springframework.stereotype.Component

// Implement 레이어. studio가 넘긴 심사 요청이 저장할 수 있는 모양인지 본다. DB를 쓰지 않는다.
// 내용의 규칙(제목 길이, 장르 등)은 studio가 이미 확인했다. 여기서는 review가 열쇠로 쓰는 값만 본다.
@Component
class ReviewRequestValidator {
    // 확인한 심사 id를 돌려준다. 맞지 않으면 예외를 던진다.
    fun validate(rawReviewRequestId: String, snapshot: ReviewSnapshot): ReviewId {
        val reviewId = ReviewId.parse(rawReviewRequestId) ?: throw InvalidReviewRequestException()
        val valid = PROJECT_ID.matches(snapshot.projectId) &&
            ACCOUNT_ID.matches(snapshot.ownerId) &&
            snapshot.contentVersion >= 1 &&
            snapshot.productCode.length in 1..MAX_PRODUCT_CODE_LENGTH &&
            snapshot.title.length in 1..MAX_TITLE_LENGTH
        if (!valid) {
            throw InvalidReviewRequestException()
        }
        return reviewId
    }

    companion object {
        private val PROJECT_ID = Regex("^prj_[0-9a-f]{32}$")
        private val ACCOUNT_ID = Regex("^usr_[0-9a-f]{32}$")

        // review 테이블의 컬럼 길이와 같다. studio의 규칙과도 같다.
        const val MAX_PRODUCT_CODE_LENGTH = 50
        const val MAX_TITLE_LENGTH = 200
    }
}
