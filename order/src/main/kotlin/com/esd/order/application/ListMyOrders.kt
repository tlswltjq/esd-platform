package com.esd.order.application

import com.esd.order.domain.AccountId
import com.esd.order.domain.OrderPage
import com.esd.order.domain.OrderReader
import com.esd.order.domain.PageValidator
import org.springframework.stereotype.Service

// Business 레이어. 구매자의 주문을 최근 순으로 한 페이지 읽는다.
// 조회만 하므로 트랜잭션을 열지 않는다.
@Service
class ListMyOrders(
    private val pageValidator: PageValidator,
    private val orderReader: OrderReader,
) {
    fun execute(buyerId: AccountId, page: Int, size: Int): OrderPage {
        val query = pageValidator.validate(page, size)
        return orderReader.findPage(buyerId, query)
    }
}
