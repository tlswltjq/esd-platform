package com.esd.order.domain

import com.esd.order.storage.OrderEntity
import com.esd.order.storage.OrderRepository
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component

// Implement 레이어. 새 주문 저장을 맡는다.
@Component
class OrderAppender(
    private val orderRepository: OrderRepository,
) {
    // 같은 멱등 키의 주문이 이미 있으면 DuplicateOrderRequestException이다.
    fun append(order: Order) {
        val entity = OrderEntity(
            orderId = order.id.value,
            buyerId = order.buyerId.value,
            requestId = order.requestId,
            productCode = order.productCode,
            title = order.title,
            contentVersion = order.contentVersion,
            amount = order.amount,
            currency = order.currency,
            status = order.status.name,
            createdAt = order.createdAt,
            expiresAt = order.expiresAt,
        )
        try {
            // 유일 제약 위반을 여기서 알아채려고 바로 DB에 보낸다. 이 저장 하나가 트랜잭션이다.
            orderRepository.saveAndFlush(entity)
        } catch (e: DataIntegrityViolationException) {
            val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
            if (violated.contains(OrderEntity.UNIQUE_REQUEST_CONSTRAINT)) {
                throw DuplicateOrderRequestException()
            }
            throw e
        }
    }
}
