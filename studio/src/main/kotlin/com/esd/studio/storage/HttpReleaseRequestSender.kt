package com.esd.studio.storage

import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxRejectedException
import com.esd.outbox.OutboxUnavailableException
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. 출시 요청의 outbox 한 건을 catalog의 내부 API로 보낸다. KafkaOutboxSender가 RELEASE_REQUEST일 때 호출한다.
// 출시 요청은 아직 HTTP다. Kafka로 옮기면 이 class는 없어진다(#450).
// 본문은 outbox에 저장된 payload를 그대로 보낸다. DB는 읽지 않는다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(CatalogServiceProperties::class)
class HttpReleaseRequestSender(
    restClientBuilder: RestClient.Builder,
    catalog: CatalogServiceProperties,
    clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val catalogClient: RestClient = restClientBuilder.clone().baseUrl(catalog.url).build()
    private val catalogTokenSigner = ServiceTokenSigner(audience = "catalog", kid = catalog.internalToken.kid, base64Key = catalog.internalToken.key, clock = clock)

    // catalog가 정한 releasedAt을 돌려준다.
    //   4xx       -> OutboxRejectedException. 다시 보내지 않는다.
    //   그 밖의 실패 -> OutboxUnavailableException. relay가 다시 보낸다.
    fun send(message: OutboxMessage): String {
        try {
            return sendReleaseRequest(message)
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
            // 연결 실패, 타임아웃, 읽지 못한 응답 본문.
            log.warn("outbox 전달에 실패했다. type={} id={} {}", message.type, message.id, e.javaClass.simpleName)
            throw OutboxUnavailableException(e)
        }
    }

    // catalog의 POST /internal/releases. 본문은 outbox에 저장된 payload 그대로다.
    // catalog가 정한 releasedAt을 돌려준다. 2xx인데 releasedAt이 없으면 전달하지 못한 것으로 본다(다시 시도한다).
    private fun sendReleaseRequest(message: OutboxMessage): String {
        val answer = catalogClient.post()
            .uri("/internal/releases")
            .header(ServiceTokenSigner.HEADER, catalogTokenSigner.sign())
            .contentType(MediaType.APPLICATION_JSON)
            .body(message.payload)
            .retrieve()
            .body(ReleaseAnswer::class.java)
        val releasedAt = answer?.releasedAt ?: run {
            log.warn("catalog의 응답에 releasedAt이 없다. id={}", message.id)
            throw OutboxUnavailableException(null)
        }
        // DB(timestamptz)는 마이크로초까지 담는다.
        return releasedAt.truncatedTo(ChronoUnit.MICROS).toString()
    }

    // catalog의 응답에서 쓰는 값만 읽는다.
    @JsonIgnoreProperties(ignoreUnknown = true)
    private class ReleaseAnswer(
        val releasedAt: Instant? = null,
    )
}
