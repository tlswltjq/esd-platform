package com.esd.order.domain

import com.esd.outbox.OutboxStore
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Implement 레이어. 발행할 것을 outbox에 넣는다. 종류와 payload를 정하고, 저장은 outbox library(OutboxStore)가 한다.
// Business가 연 트랜잭션 안에서, 그 업무 변경과 함께 호출한다. 그래야 변경과 발행할 것이 함께 저장되거나 함께 사라진다.
// 그 트랜잭션이 commit되면 outbox library가 한 번 바로 발행해 본다. 남은 것은 relay가 발행한다.
@Component
class OutboxAppender(
    private val outboxStore: OutboxStore,
    private val jsonMapper: JsonMapper,
) {
    // 방금 PAID가 된 주문. payload는 topic order.order-paid에 발행되는 본문이다.
    // 누가(buyerId) 무엇을(productCode, title, contentVersion) 샀는지를 싣는다. 받는 쪽이 order를 다시 조회하지 않아도 된다.
    // title은 구매자가 본 글자 그대로라 따옴표나 역슬래시가 들어갈 수 있다. 그래서 문자열을 잇지 않고 JsonMapper로 만든다.
    fun appendOrderPaid(order: Order) {
        val paidAt = checkNotNull(order.paidAt) { "PAID가 된 시각이 없는 주문이다" }
        val payload = jsonMapper.writeValueAsString(
            linkedMapOf(
                "orderId" to order.id.value,
                "buyerId" to order.buyerId.value,
                "productCode" to order.productCode,
                "title" to order.title,
                "contentVersion" to order.contentVersion,
                "paidAt" to paidAt.toString(),
            ),
        )
        outboxStore.append(OutboxType.ORDER_PAID.name, order.id.value, payload, paidAt)
    }
}
