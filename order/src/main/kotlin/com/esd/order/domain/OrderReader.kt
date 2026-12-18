package com.esd.order.domain

import com.esd.order.storage.OrderEntity
import com.esd.order.storage.OrderRepository
import org.springframework.stereotype.Component

// Implement 레이어. 주문 조회를 맡는다.
@Component
class OrderReader(
    private val orderRepository: OrderRepository,
) {
    // 그 구매자가 그 멱등 키로 만든 주문. 많아야 하나다.
    fun findByRequest(buyerId: AccountId, requestId: String): Order? =
        orderRepository.findByBuyerIdAndRequestId(buyerId.value, requestId)?.toOrder()

    private fun OrderEntity.toOrder(): Order = Order(
        id = OrderId(orderId),
        buyerId = AccountId(buyerId),
        requestId = requestId,
        productCode = productCode,
        title = title,
        contentVersion = contentVersion,
        amount = amount,
        currency = currency,
        status = OrderStatus.valueOf(status),
        createdAt = createdAt,
        expiresAt = expiresAt,
    )
}
