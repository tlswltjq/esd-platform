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
    val createdAt: Instant,
    val paidAt: Instant?,
) {
    fun isPaid(): Boolean = status == PaymentStatus.PAID

    fun isCanceled(): Boolean = status == PaymentStatus.CANCELED

    // 차감을 마쳤다. order가 알려 준 금액을 담아 PAID로 바꾼 결제.
    fun paid(order: OrderAdmission, now: Instant): Payment =
        copy(amount = order.amount, currency = order.currency, status = PaymentStatus.PAID, paidAt = now)

    // 차감하지 않고 끝낸 결제. order가 금액을 알려 줬으면 함께 담는다.
    fun canceled(order: OrderAdmission? = null): Payment =
        copy(amount = order?.amount ?: amount, currency = order?.currency ?: currency, status = PaymentStatus.CANCELED)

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

// admission에 대한 order의 답. OrderAdmissionRequester가 돌려준다.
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

// 결제 시도 한 번의 결과. PaymentProcessor가 트랜잭션 안에서 정한다.
// 예외로 던지지 않고 값으로 돌려준다. 취소를 커밋한 뒤에 PayOrder가 이 값으로 응답하거나 예외를 던진다.
sealed interface PayAttempt {
    // 차감했다. 이미 차감한 결제를 다시 만났으면 created가 false다.
    class Paid(val payment: Payment, val created: Boolean) : PayAttempt

    // 잔액이 부족해 취소했다. payment는 취소된 결제다.
    class Insufficient(val payment: Payment) : PayAttempt

    // order가 주문을 내주지 않아 취소했다. reason이 그 이유다.
    class Refused(val reason: OrderRefusedException) : PayAttempt

    // 기다리는 사이 다른 요청이 그 결제를 취소했다.
    data object CanceledMeanwhile : PayAttempt

    // order에 결과를 전달해야 하는 결제. 이번 시도에서 끝난 결제(방금 차감했거나 잔액 부족으로 취소했다)다. 없으면 null이다.
    // order가 거절한 결제는 주문이 그 결제의 몫으로 잡히지 않았으니 전달할 것이 없다.
    fun paymentToDeliver(): Payment? = when (this) {
        is Paid -> payment.takeIf { created }
        is Insufficient -> payment
        is Refused, CanceledMeanwhile -> null
    }

    // 응답할 결과. 결제하지 못했으면 그 이유를 예외로 던진다.
    // 기다리는 사이 취소됐으면 null이다. 새 결제로 처음부터 다시 해야 한다.
    fun result(): PayResult? = when (this) {
        is Paid -> PayResult(payment, created)
        is Insufficient -> throw InsufficientBalanceException()
        is Refused -> throw reason
        CanceledMeanwhile -> null
    }
}
