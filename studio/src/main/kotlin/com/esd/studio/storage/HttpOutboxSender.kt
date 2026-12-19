package com.esd.studio.storage

import com.esd.outbox.OutboxMessage
import com.esd.outbox.OutboxRejectedException
import com.esd.outbox.OutboxSender
import com.esd.outbox.OutboxUnavailableException
import com.esd.studio.domain.OutboxType
import com.esd.studio.domain.releaseRequestIdOf
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. outbox library의 port OutboxSender의 HTTP 구현이다. outbox의 한 건을 받는 서비스의 내부 API로 보낸다.
// 종류마다 받는 서비스와 경로가 정해져 있다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
// Kafka로 바꿀 때는 이 class 대신 다른 구현을 둔다(#401).
@Component
@EnableConfigurationProperties(ReviewServiceProperties::class, CatalogServiceProperties::class)
class HttpOutboxSender(
    restClientBuilder: RestClient.Builder,
    review: ReviewServiceProperties,
    catalog: CatalogServiceProperties,
    private val releaseRequestRepository: ReleaseRequestRepository,
    private val reviewRequestRepository: ReviewRequestRepository,
) : OutboxSender {
    private val log = LoggerFactory.getLogger(javaClass)
    private val reviewClient: RestClient = restClientBuilder.clone().baseUrl(review.url).build()
    private val reviewTokenSigner = ServiceTokenSigner(audience = "review", kid = review.internalToken.kid, base64Key = review.internalToken.key)
    private val catalogClient: RestClient = restClientBuilder.clone().baseUrl(catalog.url).build()
    private val catalogTokenSigner = ServiceTokenSigner(audience = "catalog", kid = catalog.internalToken.kid, base64Key = catalog.internalToken.key)

    override fun send(message: OutboxMessage): String? {
        try {
            return when (OutboxType.valueOf(message.type)) {
                OutboxType.REVIEW_REQUEST -> sendReviewRequest(message)
                OutboxType.RELEASE_REQUEST -> sendReleaseRequest(message)
            }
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

    // review의 POST /internal/review-requests. 본문은 outbox에 저장된 payload 그대로다. 응답에서 쓸 값은 없다.
    private fun sendReviewRequest(message: OutboxMessage): String? {
        reviewClient.post()
            .uri("/internal/review-requests")
            .header(ServiceTokenSigner.HEADER, reviewTokenSigner.sign())
            .contentType(MediaType.APPLICATION_JSON)
            .body(message.payload)
            .retrieve()
            .toBodilessEntity()
        return null
    }

    // catalog의 POST /internal/releases. payload에는 출시 요청 id만 있다. 스냅샷은 그 출시 요청이 가리키는 승인된 심사 요청에서 읽는다.
    // 스냅샷은 저장한 뒤 바뀌지 않으므로 언제 읽어도 같다. 심사한 내용과 글자 하나 다르지 않게 보낸다.
    // catalog가 정한 releasedAt을 돌려준다. 2xx인데 releasedAt이 없으면 전달하지 못한 것으로 본다(다시 시도한다).
    private fun sendReleaseRequest(message: OutboxMessage): String {
        val releaseRequestId = releaseRequestIdOf(message.payload).value
        val releaseRequest = releaseRequestRepository.findById(releaseRequestId).orElseThrow { IllegalStateException("출시 요청이 없다") }
        val snapshot = reviewRequestRepository.findById(releaseRequest.reviewRequestId)
            .orElseThrow { IllegalStateException("심사 요청이 없다") }.snapshot
        val answer = catalogClient.post()
            .uri("/internal/releases")
            .header(ServiceTokenSigner.HEADER, catalogTokenSigner.sign())
            .contentType(MediaType.APPLICATION_JSON)
            .body("""{"releaseRequestId":"$releaseRequestId","snapshot":$snapshot}""")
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
