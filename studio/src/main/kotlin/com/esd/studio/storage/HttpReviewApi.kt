package com.esd.studio.storage

import com.fasterxml.jackson.annotation.JsonRawValue
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. ReviewApi의 HTTP 구현이다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(ReviewServiceProperties::class)
class HttpReviewApi(
    restClientBuilder: RestClient.Builder,
    review: ReviewServiceProperties,
) : ReviewApi {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(review.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "review", kid = review.internalToken.kid, base64Key = review.internalToken.key)

    override fun sendReviewRequest(reviewRequestId: String, requestedAt: Instant, snapshotJson: String) {
        try {
            restClient.post()
                .uri("/internal/review-requests")
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ReviewRequestMessage(reviewRequestId, requestedAt, snapshotJson))
                .retrieve()
                .toBodilessEntity()
        } catch (e: RestClientResponseException) {
            // review가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 review의 로그를 찾는다.
            log.error("review가 심사 요청을 받지 않았다. status={}", e.statusCode.value())
            throw ReviewCallFailedException(e)
        } catch (e: RestClientException) {
            // 닿지 못했거나 시간 안에 답이 없다.
            log.error("review에 닿지 못했다. {}", e.javaClass.simpleName)
            throw ReviewCallFailedException(e)
        }
    }

    // review의 POST /internal/review-requests가 받는 본문.
    private class ReviewRequestMessage(
        val reviewRequestId: String,
        val requestedAt: Instant,
        // 이미 JSON으로 굳힌 스냅샷을 그대로 끼워 넣는다. DB에 저장한 것과 글자 하나 다르지 않게 보낸다.
        @get:JsonRawValue val snapshot: String,
    )
}
