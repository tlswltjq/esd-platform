package com.esd.review.domain

// 심사의 id. studio가 만든 심사 요청 id("rvw_" + 16진수 32자)를 그대로 쓴다. review는 id를 만들지 않는다.
// 두 서비스가 같은 값으로 같은 심사를 가리키므로, 결과를 알릴 때 따로 맞춰 볼 표가 필요 없다.
@JvmInline
value class ReviewId(val value: String) {
    companion object {
        private val PATTERN = Regex("^rvw_[0-9a-f]{32}$")

        // 모양이 맞지 않으면 null이다.
        fun parse(raw: String?): ReviewId? = raw?.takeIf { PATTERN.matches(it) }?.let { ReviewId(it) }
    }
}
