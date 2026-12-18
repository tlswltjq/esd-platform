package com.esd.payment.domain

import java.time.Instant

// 재화(캐시)의 잔액. 계정 하나에 하나다. 1 캐시는 1원이다.
// 한 번도 충전하지 않은 계정은 행이 없고 잔액은 0이다.
data class Wallet(
    val accountId: AccountId,
    val balance: Long,
)

// 원장(ledger)의 한 줄. 잔액이 바뀔 때마다 한 줄을 더한다. 고치거나 지우지 않는다.
data class WalletEntry(
    val id: WalletEntryId,
    val accountId: AccountId,
    val type: WalletEntryType,
    // 바뀐 금액. 항상 양수이고, 늘었는지 줄었는지는 type이 말한다.
    val amount: Long,
    // 이 줄을 반영한 뒤의 잔액.
    val balanceAfter: Long,
    // 충전 요청의 멱등 키. 계정마다 유일하다. 충전에만 있다.
    val requestId: String?,
    // 차감한 결제. 결제에만 있다.
    val paymentId: PaymentId?,
    val createdAt: Instant,
)

enum class WalletEntryType {
    // 충전. 잔액이 늘어난다.
    CHARGE,

    // 주문 결제. 잔액이 줄어든다.
    PAYMENT,
}

// 검증을 거친 충전 요청(ChargeRequestValidator).
data class ChargeRequest(
    val requestId: String,
    val amount: Long,
)

// 충전의 결과. 같은 멱등 키의 충전이 이미 있어 그것을 돌려줬으면 created가 false다.
data class ChargeResult(
    val entry: WalletEntry,
    val created: Boolean,
)
