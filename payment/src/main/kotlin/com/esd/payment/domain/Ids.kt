package com.esd.payment.domain

import java.util.UUID

// 식별자들. 모두 "접두어_" + 무작위 UUID의 16진수 32자다. 순번이 아니라서 하나를 알아도 다른 것을 짐작할 수 없다.
// 엔티티 대신 이 값들이 Business와 api로 올라간다.

// auth가 만든 계정 id. payment는 만들지 않고 받기만 한다.
@JvmInline
value class AccountId(val value: String) {
    companion object {
        private val PATTERN = Regex("^usr_[0-9a-f]{32}$")

        // 형식이 맞지 않으면 null이다.
        fun parse(raw: String?): AccountId? = raw?.takeIf { PATTERN.matches(it) }?.let { AccountId(it) }
    }
}

// 원장 한 줄의 id.
@JvmInline
value class WalletEntryId(val value: String) {
    companion object {
        fun generate(): WalletEntryId = WalletEntryId("wle_" + UUID.randomUUID().toString().replace("-", ""))
    }
}

// order가 만든 주문 id. payment는 만들지 않고 받기만 한다.
@JvmInline
value class OrderId(val value: String) {
    companion object {
        private val PATTERN = Regex("^ord_[0-9a-f]{32}$")

        // 형식이 맞지 않으면 null이다.
        fun parse(raw: String?): OrderId? = raw?.takeIf { PATTERN.matches(it) }?.let { OrderId(it) }
    }
}

// 결제 id. order에도 같은 값이 저장된다.
@JvmInline
value class PaymentId(val value: String) {
    companion object {
        private val PATTERN = Regex("^pay_[0-9a-f]{32}$")

        fun generate(): PaymentId = PaymentId("pay_" + UUID.randomUUID().toString().replace("-", ""))

        // 형식이 맞지 않으면 null이다.
        fun parse(raw: String?): PaymentId? = raw?.takeIf { PATTERN.matches(it) }?.let { PaymentId(it) }
    }
}
