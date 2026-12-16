package com.esd.review.domain

import org.springframework.stereotype.Component

// Implement 레이어. 반려 사유가 받을 수 있는 값인지 본다. DB를 쓰지 않는다.
@Component
class RejectionReasonValidator {
    // 앞뒤 공백을 뗀 사유를 돌려준다. 비었거나 길면 예외를 던진다. 창작자가 무엇을 고쳐야 하는지 알 수 있어야 한다.
    fun validate(rawReason: String?): String {
        val reason = rawReason?.trim().orEmpty()
        if (reason.isEmpty() || reason.length > MAX_LENGTH) {
            throw InvalidRejectionReasonException()
        }
        return reason
    }

    companion object {
        // review.rejection_reason 컬럼의 길이와 같다.
        const val MAX_LENGTH = 2000
    }
}
