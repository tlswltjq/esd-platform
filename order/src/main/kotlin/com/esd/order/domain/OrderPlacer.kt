package com.esd.order.domain

import com.esd.order.storage.OrderRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 주문을 넣는다(place). 같은 멱등 키의 요청은 주문 하나로 모은다.
@Component
class OrderPlacer(
    private val orderRepository: OrderRepository,
) {
    // 그 구매자가 같은 멱등 키로 이미 넣은 주문. 없으면 null이다.
    // 같은 키인데 내용이 다르면 RequestIdReusedException이다.
    fun findPlaced(buyerId: AccountId, request: OrderRequest): PlacedOrder? {
        val existing = orderRepository.findByRequest(buyerId, request.requestId) ?: return null
        if (!existing.matches(request)) {
            throw RequestIdReusedException()
        }
        return PlacedOrder(existing, created = false)
    }

    // 상품의 지금 값을 주문에 담아 저장한다. 이후 상품이 바뀌어도 주문은 그대로다.
    fun place(buyerId: AccountId, request: OrderRequest, product: CatalogProduct): PlacedOrder {
        // DB(timestamptz)는 마이크로초까지 담는다.
        val createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val order = Order(
            id = OrderId.generate(),
            buyerId = buyerId,
            requestId = request.requestId,
            productCode = product.productCode,
            title = product.title,
            contentVersion = product.contentVersion,
            amount = product.price,
            currency = product.currency,
            status = OrderStatus.PENDING,
            createdAt = createdAt,
            expiresAt = createdAt.plus(Order.PAYMENT_WINDOW),
        )
        try {
            orderRepository.append(order)
        } catch (e: DuplicateOrderRequestException) {
            // 같은 키의 요청이 동시에 와서 다른 쪽이 먼저 저장했다. 그 주문을 돌려준다.
            return findPlaced(buyerId, request) ?: throw e
        }
        return PlacedOrder(order, created = true)
    }
}
