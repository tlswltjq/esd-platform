package com.esd.order.api

import com.esd.order.application.CreateOrder
import com.esd.order.application.GetMyOrder
import com.esd.order.application.ListMyOrders
import com.esd.order.domain.Order
import com.esd.order.domain.OrderPage
import java.time.Instant
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 요청을 받아 Business에 넘기고 응답을 만든다. 기능 하나에 Business 클래스 하나가 대응한다.
// 누가 호출할 수 있는지는 여기에 적지 않는다. SecurityConfiguration에 경로별로 모여 있다(구매자만).
// @AuthenticationPrincipal은 Security가 내부 토큰에서 확인해 둔 "요청한 계정"을 받는다.
@RestController
class OrderController(
    private val createOrder: CreateOrder,
    private val listMyOrders: ListMyOrders,
    private val getMyOrder: GetMyOrder,
) {
    // 내 주문의 목록. 최근 순이다.
    @GetMapping("/orders")
    fun list(
        @AuthenticationPrincipal buyer: AccountCaller,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): OrderListResponse = OrderListResponse.from(listMyOrders.execute(buyer.accountId, page, size))

    // 내 주문 하나. 없는 주문, 남의 주문, id 형식 오류는 모두 404다.
    @GetMapping("/orders/{orderId}")
    fun get(@AuthenticationPrincipal buyer: AccountCaller, @PathVariable orderId: String): OrderResponse =
        OrderResponse.from(getMyOrder.execute(buyer.accountId, orderId))

    // 새 주문이면 201, 같은 requestId의 주문이 이미 있어 그것을 돌려주면 200이다.
    @PostMapping("/orders")
    fun create(@AuthenticationPrincipal buyer: AccountCaller, @RequestBody request: CreateOrderRequest): ResponseEntity<OrderResponse> {
        val placed = createOrder.execute(buyer.accountId, request.requestId, request.productCode, request.contentVersion, request.amount)
        val status = if (placed.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(OrderResponse.from(placed.order))
    }
}

// 값이 빠진 요청을 ORDER-003으로 답하려고 모두 nullable로 받는다. 규칙은 OrderRequestValidator에 있다.
class CreateOrderRequest(
    // 구매자가 만든 멱등 키(UUID). 같은 값으로 다시 보내면 주문이 하나 더 생기지 않는다.
    val requestId: String?,
    val productCode: String?,
    // 구매자가 본 상품의 버전과 가격.
    val contentVersion: Long?,
    val amount: Long?,
)

data class OrderResponse(
    val id: String,
    val requestId: String,
    val productCode: String,
    val title: String,
    val contentVersion: Long,
    val amount: Long,
    val currency: String,
    val status: String,
    val createdAt: Instant,
    val expiresAt: Instant,
) {
    companion object {
        fun from(order: Order): OrderResponse = OrderResponse(
            id = order.id.value,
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
    }
}

data class OrderListResponse(
    val items: List<OrderResponse>,
    val page: Int,
    val size: Int,
    val total: Long,
) {
    companion object {
        fun from(page: OrderPage): OrderListResponse =
            OrderListResponse(page.items.map { OrderResponse.from(it) }, page.page, page.size, page.total)
    }
}
