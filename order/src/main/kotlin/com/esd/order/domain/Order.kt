package com.esd.order.domain

import java.time.Duration
import java.time.Instant

// 주문. 구매자가 상품 하나를 그 시점의 버전과 가격으로 사겠다고 한 기록이다.
// title, contentVersion, amount, currency는 주문할 때 catalog에서 읽은 값이다. 이후 상품이 바뀌어도 주문은 그대로다.
data class Order(
    val id: OrderId,
    val buyerId: AccountId,
    // 구매자가 만든 멱등 키. 구매자마다 유일하다.
    val requestId: String,
    val productCode: String,
    val title: String,
    val contentVersion: Long,
    val amount: Long,
    val currency: String,
    val status: OrderStatus,
    val createdAt: Instant,
    // 이 시각까지 결제를 시작할 수 있다.
    val expiresAt: Instant,
    // 이 주문을 잡은 결제. 결제 중이거나 결제가 끝난 주문에만 있다.
    val paymentId: PaymentId? = null,
    // 주문이 PAID가 된 시각. order가 결제 결과를 적용한 시각이다. PAID가 아니면 없다.
    val paidAt: Instant? = null,
) {
    // 같은 멱등 키로 다시 온 요청이 처음 요청과 같은 내용인가.
    fun matches(request: OrderRequest): Boolean =
        productCode == request.productCode && contentVersion == request.contentVersion && amount == request.amount

    // 결제를 시작할 수 있는 시각이 지났는가.
    fun isExpiredAt(now: Instant): Boolean = !expiresAt.isAfter(now)

    // 그 결제가 이 주문을 잡고 결제 중인가.
    fun isProcessingBy(paymentId: PaymentId): Boolean = status == OrderStatus.PAYMENT_PROCESSING && this.paymentId == paymentId

    // 그 결제로 그 상태(PAID, FAILED)가 된 주문인가.
    fun isClosedBy(paymentId: PaymentId, status: OrderStatus): Boolean = this.status == status && this.paymentId == paymentId

    // 그 결제의 몫으로 잡는다. 다른 결제가 잡고 있었으면 그 결제로 바꿔 잡는다.
    fun heldBy(paymentId: PaymentId): Order = copy(status = OrderStatus.PAYMENT_PROCESSING, paymentId = paymentId)

    // 결제 중인 주문을 PAID로 끝낸다. 끝낸 결제와 끝낸 시각을 남긴다.
    fun paid(now: Instant): Order = copy(status = OrderStatus.PAID, paidAt = now)

    // 결제 중인 주문을 FAILED로 끝낸다. 끝낸 결제는 남긴다.
    fun failed(): Order = copy(status = OrderStatus.FAILED)

    // 결제 중인 주문을 PENDING으로 되돌린다. 결제를 비운다.
    fun reopened(): Order = copy(status = OrderStatus.PENDING, paymentId = null)

    companion object {
        // 주문을 만든 뒤 결제할 수 있는 시간.
        val PAYMENT_WINDOW: Duration = Duration.ofMinutes(30)
    }
}

// PENDING -> PAYMENT_PROCESSING -> PAID | FAILED. 결제가 취소되면 PAYMENT_PROCESSING -> PENDING.
// 만료된 PENDING은 EXPIRED가 된다. PAID, FAILED, EXPIRED는 끝난 상태다.
enum class OrderStatus {
    PENDING,
    // payment가 결제 중이다. 만료 처리는 이 상태를 건드리지 않는다.
    PAYMENT_PROCESSING,
    PAID,
    FAILED,
    EXPIRED,
}

// 주문 생성의 결과. 같은 멱등 키의 주문이 이미 있어 그것을 돌려줬으면 created가 false다.
data class PlacedOrder(
    val order: Order,
    val created: Boolean,
)
