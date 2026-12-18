package com.esd.order.storage

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository

interface OrderRepository : JpaRepository<OrderEntity, String> {
    fun findByBuyerIdAndRequestId(buyerId: String, requestId: String): OrderEntity?

    fun findByOrderIdAndBuyerId(orderId: String, buyerId: String): OrderEntity?

    fun findByBuyerId(buyerId: String, pageable: Pageable): Page<OrderEntity>
}
