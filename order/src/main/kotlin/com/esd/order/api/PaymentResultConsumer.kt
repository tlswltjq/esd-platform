package com.esd.order.api

import com.esd.order.application.ApplyPaymentResult
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component

// Presentation 레이어. payment가 발행한 결제 결과를 Kafka에서 읽어 Business에 넘긴다(consume = 받아서 처리하다).
// HTTP 요청 대신 Kafka 메시지가 들어오는 입구다. 컨트롤러처럼 Business를 한 번 호출하기만 한다.
//   본문(JSON)을 PaymentResultMessage로 바꾸는 일 -> Kafka의 message converter(ConsumerConfiguration). 컨트롤러의 @RequestBody 자리다.
//   넘길지 다시 읽을지 정하는 일               -> error handler(ConsumerConfiguration). 컨트롤러의 ApiExceptionHandler 자리다.
// 같은 결과가 두 번 올 수 있다(at-least-once). ApplyPaymentResult가 paymentId에 멱등해서 두 번째는 그대로 둔다.
// 같은 주문의 결과는 key(주문 id)가 같아 발행된 순서대로 온다.
@Component
class PaymentResultConsumer(
    private val applyPaymentResult: ApplyPaymentResult,
) {
    @KafkaListener(topics = [TOPIC])
    fun consume(message: PaymentResultMessage) {
        applyPaymentResult.execute(message.orderId, message.paymentId, message.outcome)
    }

    companion object {
        // payment가 결제 결과(PAID, CANCELED)를 발행하는 topic.
        const val TOPIC = "payment.payment-result"
    }
}

// payment가 발행하는 본문. 빠진 필드가 있으면 Consumer에 닿기 전에 변환에 실패하고, 그 메시지는 넘긴다.
class PaymentResultMessage(
    val orderId: String,
    val paymentId: String,
    // PAID, FAILED, CANCELED.
    val outcome: String,
)
