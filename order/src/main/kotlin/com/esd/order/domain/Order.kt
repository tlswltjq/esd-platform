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
) {
    // 같은 멱등 키로 다시 온 요청이 처음 요청과 같은 내용인가.
    fun matches(request: OrderRequest): Boolean =
        productCode == request.productCode && contentVersion == request.contentVersion && amount == request.amount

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
