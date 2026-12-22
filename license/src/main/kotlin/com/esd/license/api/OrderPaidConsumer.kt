package com.esd.license.api

import com.esd.license.application.StorePaidOrder
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

// Presentation 레이어. order가 발행한 결제 완료를 Kafka에서 읽어 Business에 넘긴다(consume = 받아서 처리하다).
// HTTP 요청 대신 Kafka 메시지가 들어오는 입구다. 컨트롤러처럼 Business를 한 번 호출하기만 한다.
//   본문(JSON)을 OrderPaidMessage로 바꾸는 일 -> Kafka의 message converter(ConsumerConfiguration). 컨트롤러의 @RequestBody 자리다.
//   넘길지 다시 읽을지 정하는 일             -> error handler(ConsumerConfiguration). 컨트롤러의 ApiExceptionHandler 자리다.
// 같은 메시지가 두 번 올 수 있다(at-least-once). StorePaidOrder가 주문 id에 멱등해서 두 번째는 그대로 둔다.
@Component
class OrderPaidConsumer(
    private val storePaidOrder: StorePaidOrder,
) {
    @KafkaListener(topics = [TOPIC])
    fun consume(message: OrderPaidMessage) {
        storePaidOrder.execute(message.orderId, message.buyerId, message.productCode, message.title, message.contentVersion)
    }

    companion object {
        // order가 주문이 결제됐다고 발행하는 topic. key는 주문 id다.
        const val TOPIC = "order.order-paid"
    }
}

// order가 발행하는 본문. 빠진 필드가 있으면 Consumer에 닿기 전에 변환에 실패하고, 그 메시지는 넘긴다.
// 본문의 paidAt은 읽지 않는다. 구매분의 시각(acquiredAt)은 license가 저장한 시각이다.
class OrderPaidMessage(
    val orderId: String,
    val buyerId: String,
    val productCode: String,
    val title: String,
    val contentVersion: Long,
)
