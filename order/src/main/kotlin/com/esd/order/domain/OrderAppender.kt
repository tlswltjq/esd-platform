package com.esd.order.domain

import com.esd.order.storage.OrderStore
import org.springframework.stereotype.Component

// Implement 레이어. 새 주문 저장을 맡는다.
@Component
class OrderAppender(
    private val orderStore: OrderStore,
) {
    // 같은 멱등 키의 주문이 이미 있으면 DuplicateOrderRequestException이다.
    fun append(order: Order) = orderStore.append(order)
}
