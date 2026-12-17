package com.esd.catalog.domain

// 출시의 id. studio가 만든 출시 요청 id("rel_" + 16진수 32자)를 그대로 쓴다. catalog는 id를 만들지 않는다.
@JvmInline
value class ReleaseId(val value: String) {
    companion object {
        private val PATTERN = Regex("^rel_[0-9a-f]{32}$")

        // 모양이 맞지 않으면 null이다.
        fun parse(raw: String?): ReleaseId? = raw?.takeIf { PATTERN.matches(it) }?.let { ReleaseId(it) }
    }
}
