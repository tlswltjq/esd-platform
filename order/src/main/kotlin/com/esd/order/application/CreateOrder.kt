package com.esd.order.application

import com.esd.order.domain.AccountId
import com.esd.order.domain.CatalogProductReader
import com.esd.order.domain.DuplicateOrderRequestException
import com.esd.order.domain.FreeProductException
import com.esd.order.domain.Order
import com.esd.order.domain.OrderAppender
import com.esd.order.domain.OrderId
import com.esd.order.domain.OrderReader
import com.esd.order.domain.OrderRequest
import com.esd.order.domain.OrderRequestValidator
import com.esd.order.domain.OrderStatus
import com.esd.order.domain.PlacedOrder
import com.esd.order.domain.ProductChangedException
import com.esd.order.domain.ProductNotFoundException
import com.esd.order.domain.RequestIdReusedException
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Service

// Business 레이어. 구매자의 주문을 만든다. 상품의 값은 정본인 catalog에서 읽어 주문에 저장한다.
@Service
class CreateOrder(
    private val orderRequestValidator: OrderRequestValidator,
    private val orderReader: OrderReader,
    private val catalogProductReader: CatalogProductReader,
    private val orderAppender: OrderAppender,
) {
    // 트랜잭션을 열지 않는다. catalog HTTP 호출 동안 DB 연결을 쥐지 않기 위해서다.
    // DB 쓰기는 주문 저장 하나뿐이라 묶을 것이 없다. 동시에 온 같은 요청은 유일 제약 (구매자, requestId)이 하나만 통과시킨다.
    fun execute(buyerId: AccountId, requestId: String?, productCode: String?, contentVersion: Long?, amount: Long?): PlacedOrder {
        val request = orderRequestValidator.validate(requestId, productCode, contentVersion, amount)

        // 멱등하다. 같은 키의 주문이 있으면 catalog를 호출하지 않고 그 주문을 돌려준다.
        orderReader.findByRequest(buyerId, request.requestId)?.let { return replay(it, request) }

        val product = catalogProductReader.find(request.productCode) ?: throw ProductNotFoundException()
        // 구매자가 본 버전과 가격으로만 주문한다.
        if (product.contentVersion != request.contentVersion || product.price != request.amount) {
            throw ProductChangedException()
        }
        if (product.price == 0L) {
            throw FreeProductException()
        }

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
            orderAppender.append(order)
        } catch (e: DuplicateOrderRequestException) {
            // 같은 키의 요청이 동시에 와서 다른 쪽이 먼저 저장했다. 그 주문을 돌려준다.
            val saved = orderReader.findByRequest(buyerId, request.requestId) ?: throw e
            return replay(saved, request)
        }
        return PlacedOrder(order, created = true)
    }

    private fun replay(existing: Order, request: OrderRequest): PlacedOrder {
        if (!existing.matches(request)) {
            throw RequestIdReusedException()
        }
        return PlacedOrder(existing, created = false)
    }
}
