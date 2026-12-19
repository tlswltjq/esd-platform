package com.esd.studio.domain

import java.util.UUID

// 식별자들. 모두 "접두어_" + 무작위 UUID의 16진수 32자다. 순번이 아니라서 하나를 알아도 다른 것을 짐작할 수 없다.
// 엔티티 대신 이 값들이 Business와 api로 올라간다.

// auth가 만든 계정 id. studio는 만들지 않고 받기만 한다.
@JvmInline
value class AccountId(val value: String) {
    companion object {
        private val PATTERN = Regex("^usr_[0-9a-f]{32}$")

        // 모양이 맞지 않으면 null이다.
        fun parse(raw: String?): AccountId? = raw?.takeIf { PATTERN.matches(it) }?.let { AccountId(it) }
    }
}

@JvmInline
value class ProjectId(val value: String) {
    companion object {
        private val PATTERN = Regex("^prj_[0-9a-f]{32}$")

        fun generate(): ProjectId = ProjectId("prj_" + randomHex())

        // 모양이 맞지 않으면 null이다.
        fun parse(raw: String?): ProjectId? = raw?.takeIf { PATTERN.matches(it) }?.let { ProjectId(it) }
    }
}

@JvmInline
value class BuildId(val value: String) {
    companion object {
        fun generate(): BuildId = BuildId("bld_" + randomHex())
    }
}

@JvmInline
value class ReviewRequestId(val value: String) {
    companion object {
        private val PATTERN = Regex("^rvw_[0-9a-f]{32}$")

        fun generate(): ReviewRequestId = ReviewRequestId("rvw_" + randomHex())

        // 모양이 맞지 않으면 null이다.
        fun parse(raw: String?): ReviewRequestId? = raw?.takeIf { PATTERN.matches(it) }?.let { ReviewRequestId(it) }
    }
}

// 출시 요청의 id. catalog도 이 값을 출시의 id로 쓴다.
@JvmInline
value class ReleaseRequestId(val value: String) {
    companion object {
        private val PATTERN = Regex("^rel_[0-9a-f]{32}$")

        fun generate(): ReleaseRequestId = ReleaseRequestId("rel_" + randomHex())

        // 모양이 맞지 않으면 null이다.
        fun parse(raw: String?): ReleaseRequestId? = raw?.takeIf { PATTERN.matches(it) }?.let { ReleaseRequestId(it) }
    }
}

private fun randomHex(): String = UUID.randomUUID().toString().replace("-", "")
