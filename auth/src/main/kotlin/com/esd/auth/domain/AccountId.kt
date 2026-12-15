package com.esd.auth.domain

import java.util.UUID

// 계정 식별자. 엔티티 대신 이 값만 Business와 api로 올라간다.
// 다른 서비스가 소유자나 구매자로 저장하는 값이다. 한번 정하면 바뀌지 않는다.
// 순번이 아니라 무작위 값이라, 하나를 알아도 다른 계정의 id를 짐작할 수 없다.
@JvmInline
value class AccountId(val value: String) {
    companion object {
        private const val PREFIX = "usr_"
        private val PATTERN = Regex("^usr_[0-9a-f]{32}$")

        // "usr_" + 무작위 UUID(122비트)의 16진수 32자. 모두 36자다.
        fun generate(): AccountId = AccountId(PREFIX + UUID.randomUUID().toString().replace("-", ""))

        // 모양이 맞지 않으면 null이다.
        fun parse(raw: String?): AccountId? = raw?.takeIf { PATTERN.matches(it) }?.let { AccountId(it) }
    }
}
