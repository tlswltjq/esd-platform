package com.esd.payment.storage

import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxRejectedException
import com.esd.outbox.OutboxSender
import com.esd.outbox.OutboxUnavailableException
import com.esd.payment.domain.OutboxType
import java.time.Clock
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. outbox library의 port OutboxSender의 HTTP 구현이다. outbox의 한 건을 받는 서비스의 내부 API로 보낸다.
// 종류마다 받는 서비스와 경로가 정해져 있다. 본문은 outbox에 저장된 payload를 그대로 보낸다.
// Kafka로 바꿀 때는 이 class 대신 다른 구현을 둔다(#401).
@Component
@EnableConfigurationProperties(OrderServiceProperties::class)
class HttpOutboxSender(
    restClientBuilder: RestClient.Builder,
    order: OrderServiceProperties,
    clock: Clock,
) : OutboxSender {
    private val log = LoggerFactory.getLogger(javaClass)
    private val orderClient: RestClient = restClientBuilder.baseUrl(order.url).build()
    private val orderTokenSigner = ServiceTokenSigner(audience = "order", kid = order.internalToken.kid, base64Key = order.internalToken.key, clock = clock)

    override fun send(message: OutboxMessage): String? {
        try {
            when (OutboxType.valueOf(message.type)) {
                // POST /internal/orders/{orderId}/payment-result. key가 주문 id다.
                OutboxType.PAYMENT_RESULT -> orderClient.post()
                    .uri("/internal/orders/{orderId}/payment-result", message.key)
                    .header(ServiceTokenSigner.HEADER, orderTokenSigner.sign())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(message.payload)
                    .retrieve()
                    .toBodilessEntity()
            }
            // 응답에서 쓸 값이 없다.
            return null
        } catch (e: RestClientResponseException) {
            val status = e.statusCode.value()
            if (e.statusCode.is4xxClientError) {
                // 받는 쪽이 거절했다. 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 받는 쪽의 로그를 찾는다.
                log.error("outbox 전달이 거절됐다. type={} id={} status={}", message.type, message.id, status)
                throw OutboxRejectedException(status)
            }
            log.warn("outbox 전달에 실패했다. type={} id={} status={}", message.type, message.id, status)
            throw OutboxUnavailableException(e)
        } catch (e: RestClientException) {
            // 연결 실패, 타임아웃.
            log.warn("outbox 전달에 실패했다. type={} id={} {}", message.type, message.id, e.javaClass.simpleName)
            throw OutboxUnavailableException(e)
        }
    }
}
