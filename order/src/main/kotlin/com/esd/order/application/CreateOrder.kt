package com.esd.order.application

import com.esd.order.domain.AccountId
import com.esd.order.domain.OrderPlacer
import com.esd.order.domain.OrderRequestValidator
import com.esd.order.domain.OrderableProductFinder
import com.esd.order.domain.PlacedOrder
import org.springframework.stereotype.Service

// Business 레이어. 구매자의 주문을 만든다. 상품의 값은 정본인 catalog에서 읽어 주문에 저장한다.
@Service
class CreateOrder(
    private val orderRequestValidator: OrderRequestValidator,
    private val orderPlacer: OrderPlacer,
    private val orderableProductFinder: OrderableProductFinder,
) {
    // 트랜잭션을 열지 않는다. catalog HTTP 호출 동안 DB 연결을 쥐지 않기 위해서다.
    // DB 쓰기는 주문 저장 하나뿐이라 묶을 것이 없다. 동시에 온 같은 요청은 유일 제약 (구매자, requestId)이 하나만 통과시킨다.
    fun execute(buyerId: AccountId, requestId: String?, productCode: String?, contentVersion: Long?, amount: Long?): PlacedOrder {
        val request = orderRequestValidator.validate(requestId, productCode, contentVersion, amount)

        // 멱등하다. 같은 키의 주문이 있으면 catalog를 호출하지 않고 그 주문을 돌려준다.
        orderPlacer.findPlaced(buyerId, request)?.let { return it }

        val product = orderableProductFinder.find(request)
        return orderPlacer.place(buyerId, request, product)
    }
}
