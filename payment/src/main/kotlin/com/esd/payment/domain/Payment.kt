package com.esd.payment.domain

import java.time.Instant

// 주문 결제의 시도 하나.
data class Payment(
    val id: PaymentId,
    val orderId: OrderId,
    val accountId: AccountId,
    val method: PaymentMethod,
    // order가 알려 준 결제 금액. order의 답을 받기 전에는 없다.
    val amount: Long?,
    val currency: String?,
    val status: PaymentStatus,
    // 결과를 order에 전달했는가.
    val resultSent: Boolean,
    val createdAt: Instant,
    val paidAt: Instant?,
) {
    fun isPaid(): Boolean = status == PaymentStatus.PAID

    fun isCanceled(): Boolean = status == PaymentStatus.CANCELED

    // order에 전달할 결과. 끝난 결제(PAID, CANCELED)에만 쓴다.
    fun outcome(): PaymentOutcome = if (isPaid()) PaymentOutcome.PAID else PaymentOutcome.CANCELED
}

enum class PaymentStatus {
    // 만들어졌다. 아직 차감하지 않았다.
    PROCESSING,

    // 차감했다. 끝난 상태다.
    PAID,

    // 차감하지 않고 끝났다(잔액 부족, order의 거절). 같은 주문을 다시 결제하면 새 결제가 생긴다.
    CANCELED,
}

// 결제 수단.
enum class PaymentMethod {
    // 재화(캐시).
    WALLET,
}

// order에 전달하는 결제 결과. order의 내부 API가 받는 값과 이름이 같다.
enum class PaymentOutcome {
    // 결제됐다. 주문이 PAID가 된다.
    PAID,

    // 결제하지 않았다. 주문이 PENDING으로 돌아간다.
    CANCELED,
}

// order가 결제를 받아들이며 알려 준 값.
data class OrderAdmission(
    val amount: Long,
    val currency: String,
    val expiresAt: Instant,
) {
    // 재화로 낼 수 있는 금액인가. 1 캐시는 1원이라 KRW만 받는다.
    fun isPayableWithWallet(): Boolean = currency == "KRW" && amount > 0
}

// admission에 대한 order의 답. OrderAdmitter가 돌려준다.
sealed interface Admission {
    // 주문을 이 결제의 몫으로 잡았다.
    class Admitted(val order: OrderAdmission) : Admission

    // 주문을 내주지 않았다. reason이 그 이유다.
    class Refused(val reason: OrderRefusedException) : Admission
}

// 결제의 결과. 이미 끝난 결제를 돌려줬으면 created가 false다.
data class PayResult(
    val payment: Payment,
    val created: Boolean,
)

// 결제 시도 한 번의 결과. PayOrder가 트랜잭션 안에서 정하고, 커밋한 뒤에 이 값을 보고 order에 알리거나 응답한다.
sealed interface PayAttempt {
    // 차감했다. 이미 차감한 결제를 다시 만났으면 created가 false다.
    class Paid(val payment: Payment, val created: Boolean) : PayAttempt

    // 잔액이 부족해 취소했다. payment는 취소된 결제다.
    class Insufficient(val payment: Payment) : PayAttempt

    // order가 주문을 내주지 않아 취소했다. reason이 그 이유다.
    class Refused(val reason: OrderRefusedException) : PayAttempt

    // 기다리는 사이 다른 요청이 그 결제를 취소했다.
    data object CanceledMeanwhile : PayAttempt
}
