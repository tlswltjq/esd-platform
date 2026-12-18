package com.esd.payment.storage

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.OrderAdmission
import com.esd.payment.domain.OrderExpiredException
import com.esd.payment.domain.OrderId
import com.esd.payment.domain.OrderNotFoundException
import com.esd.payment.domain.OrderNotPayableException
import com.esd.payment.domain.OrderPaymentSender
import com.esd.payment.domain.OrderResultRejectedException
import com.esd.payment.domain.OrderUnavailableException
import com.esd.payment.domain.PaymentId
import com.esd.payment.domain.PaymentOutcome
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. OrderPaymentSender의 HTTP 구현이다. order의 결제용 내부 API를 호출한다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(OrderServiceProperties::class)
class HttpOrderPaymentSender(
    restClientBuilder: RestClient.Builder,
    order: OrderServiceProperties,
) : OrderPaymentSender {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(order.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "order", kid = order.internalToken.kid, base64Key = order.internalToken.key)

    // POST /internal/orders/{orderId}/payment-admission
    override fun admit(paymentId: PaymentId, orderId: OrderId, buyerId: AccountId): OrderAdmission {
        val body = try {
            restClient.post()
                .uri("/internal/orders/{orderId}/payment-admission", orderId.value)
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("paymentId" to paymentId.value, "buyerId" to buyerId.value))
                .retrieve()
                .body(AdmissionBody::class.java)
        } catch (e: RestClientResponseException) {
            when (e.statusCode.value()) {
                HttpStatus.NOT_FOUND.value() -> throw OrderNotFoundException()
                HttpStatus.CONFLICT.value() ->
                    // 409는 둘이다. 만료(ORDER-011)와 그 밖(ORDER-012). 응답의 code로 가린다.
                    if (e.responseBodyAsString.contains(ORDER_EXPIRED_CODE)) throw OrderExpiredException() else throw OrderNotPayableException()
            }
            // order가 거절했다(그 밖의 4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 order의 로그를 찾는다.
            log.error("order의 결제 admission이 거절됐다. status={}", e.statusCode.value())
            throw OrderUnavailableException(e)
        } catch (e: RestClientException) {
            // 연결 실패, 타임아웃, 읽지 못한 응답 본문(필수 필드 누락 포함).
            log.error("order의 결제 admission에 실패했다. {}", e.javaClass.simpleName)
            throw OrderUnavailableException(e)
        }
        if (body == null) {
            log.error("order의 결제 admission 응답 본문이 없다.")
            throw OrderUnavailableException(null)
        }
        // 요청한 주문과 결제가 아닌 응답으로 차감하지 않는다.
        if (body.orderId != orderId.value || body.paymentId != paymentId.value) {
            log.error("order가 요청한 것과 다른 주문이나 결제를 응답했다.")
            throw OrderUnavailableException(null)
        }
        return OrderAdmission(amount = body.amount, currency = body.currency, expiresAt = body.expiresAt)
    }

    // POST /internal/orders/{orderId}/payment-result
    override fun sendResult(paymentId: PaymentId, orderId: OrderId, outcome: PaymentOutcome) {
        try {
            restClient.post()
                .uri("/internal/orders/{orderId}/payment-result", orderId.value)
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapOf("paymentId" to paymentId.value, "outcome" to outcome.name))
                .retrieve()
                .toBodilessEntity()
        } catch (e: RestClientResponseException) {
            val status = e.statusCode.value()
            if (status == HttpStatus.NOT_FOUND.value() || status == HttpStatus.CONFLICT.value()) {
                // 그 주문이 이 결제로 진행 중이 아니다.
                log.warn("order가 결제 결과를 받지 않았다. status={} outcome={}", status, outcome)
                throw OrderResultRejectedException()
            }
            log.error("order의 결제 결과 전달이 거절됐다. status={}", status)
            throw OrderUnavailableException(e)
        } catch (e: RestClientException) {
            log.error("order의 결제 결과 전달에 실패했다. {}", e.javaClass.simpleName)
            throw OrderUnavailableException(e)
        }
    }

    // order 응답에서 payment가 쓰는 필드만 읽는다. 필수 필드가 없으면 읽기에 실패한다.
    @JsonIgnoreProperties(ignoreUnknown = true)
    private class AdmissionBody(
        val orderId: String,
        val paymentId: String,
        val amount: Long,
        val currency: String,
        val expiresAt: Instant,
    )

    companion object {
        private const val ORDER_EXPIRED_CODE = "\"ORDER-011\""
    }
}
