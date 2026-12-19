package com.esd.order.api

import com.esd.order.application.ApplyPaymentResult
import com.esd.order.domain.InvalidPaymentRequestException
import com.esd.order.domain.OrderNotFoundException
import com.esd.order.domain.OrderNotPayableException
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

// Presentation 레이어. payment가 발행한 결제 결과를 Kafka에서 읽어 주문에 적용한다(consume = 받아서 처리하다).
// HTTP 요청 대신 Kafka 메시지가 들어오는 입구다. 컨트롤러처럼 입력을 읽어 Business를 호출하기만 한다.
//
// 같은 결과가 두 번 올 수 있다(at-least-once). ApplyPaymentResult가 paymentId에 멱등해서 두 번째는 그대로 둔다.
// 같은 주문의 결과는 key(주문 id)가 같아 발행된 순서대로 온다.
//
// 오류는 둘로 나눈다.
//   받아들일 수 없는 결과(읽을 수 없는 본문, 없는 주문, 다른 결제의 결과, 이미 다르게 끝난 주문)
//     -> error 로그를 남기고 넘어간다. 다시 읽어도 결과가 같다. payment에 되돌려 보내지 않는다.
//   그 밖의 예외(DB에 닿지 못함 등)
//     -> 밖으로 던진다. 같은 메시지를 간격을 두고 다시 읽는다(KafkaConfiguration의 error handler).
//        그동안 그 partition의 뒤 메시지는 기다린다. 순서를 지키려는 것이다.
@Component
class PaymentResultConsumer(
    private val applyPaymentResult: ApplyPaymentResult,
    private val jsonMapper: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = [TOPIC])
    fun consume(record: ConsumerRecord<String, String>) {
        try {
            val body = jsonMapper.readTree(record.value())
            val status = applyPaymentResult.execute(
                orderId = body.get("orderId")?.asString() ?: "",
                paymentId = body.get("paymentId")?.asString(),
                outcome = body.get("outcome")?.asString(),
            )
            log.info("결제 결과를 적용했다. order={} status={}", record.key(), status)
        } catch (e: JacksonException) {
            skip(record, "본문을 읽을 수 없다")
        } catch (e: InvalidPaymentRequestException) {
            skip(record, "입력이 규칙에 맞지 않는다")
        } catch (e: OrderNotFoundException) {
            skip(record, "없는 주문이다")
        } catch (e: OrderNotPayableException) {
            skip(record, "이 결제의 결과를 받을 수 없는 주문이다")
        }
    }

    // 본문은 로그에 남기지 않는다. topic 안의 위치(partition, offset)로 찾는다.
    private fun skip(record: ConsumerRecord<String, String>, reason: String) {
        log.error("결제 결과를 넘긴다. {} key={} partition={} offset={}", reason, record.key(), record.partition(), record.offset())
    }

    companion object {
        // payment가 결제 결과(PAID, CANCELED)를 발행하는 topic.
        const val TOPIC = "payment.payment-result"
    }
}
