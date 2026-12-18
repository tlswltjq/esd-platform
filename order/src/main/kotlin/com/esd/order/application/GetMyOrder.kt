package com.esd.order.application

import com.esd.order.domain.AccountId
import com.esd.order.domain.Order
import com.esd.order.domain.OrderReader
import org.springframework.stereotype.Service

// Business 레이어. 구매자의 주문 하나를 읽는다. 남의 주문은 없는 주문과 같다.
// 조회 한 번이라 트랜잭션을 열지 않는다.
@Service
class GetMyOrder(
    private val orderReader: OrderReader,
) {
    fun execute(buyerId: AccountId, orderId: String): Order = orderReader.get(buyerId, orderId)
}
