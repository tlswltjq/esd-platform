package com.esd.order.storage

import org.springframework.data.jpa.repository.JpaRepository

interface OrderRepository : JpaRepository<OrderEntity, String> {
    fun findByBuyerIdAndRequestId(buyerId: String, requestId: String): OrderEntity?
}
