package com.esd.order.domain

import com.esd.order.storage.OrderEntity
import com.esd.order.storage.OrderRepository
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Component

// Implement 레이어. 주문 조회를 맡는다.
@Component
class OrderReader(
    private val orderRepository: OrderRepository,
) {
    // 그 구매자가 그 멱등 키로 만든 주문. 많아야 하나다.
    fun findByRequest(buyerId: AccountId, requestId: String): Order? =
        orderRepository.findByBuyerIdAndRequestId(buyerId.value, requestId)?.toOrder()

    // 그 구매자의 주문 하나. 없는 주문, 남의 주문, id 형식 오류는 모두 OrderNotFoundException이다.
    fun get(buyerId: AccountId, rawOrderId: String): Order {
        val orderId = OrderId.parse(rawOrderId) ?: throw OrderNotFoundException()
        return orderRepository.findByOrderIdAndBuyerId(orderId.value, buyerId.value)?.toOrder() ?: throw OrderNotFoundException()
    }

    // 주문의 지금 상태. 없는 주문은 OrderNotFoundException이다.
    fun getStatus(orderId: OrderId): OrderStatus =
        orderRepository.findById(orderId.value).map { OrderStatus.valueOf(it.status) }.orElseThrow { OrderNotFoundException() }

    // 그 구매자의 주문을 최근 순으로 한 페이지 읽는다. 생성 시각이 같으면 id 역순이다.
    fun findPage(buyerId: AccountId, query: PageQuery): OrderPage {
        val sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("orderId"))
        val page = orderRepository.findByBuyerId(buyerId.value, PageRequest.of(query.page, query.size, sort))
        return OrderPage(page.content.map { it.toOrder() }, query.page, query.size, page.totalElements)
    }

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
