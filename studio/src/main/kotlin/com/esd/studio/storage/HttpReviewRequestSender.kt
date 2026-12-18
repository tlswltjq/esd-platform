package com.esd.studio.storage

import com.esd.studio.domain.ReviewRequest
import com.esd.studio.domain.ReviewRequestSender
import com.esd.studio.domain.ReviewUnavailableException
import com.fasterxml.jackson.annotation.JsonRawValue
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. ReviewRequestSender의 HTTP 구현이다. review의 POST /internal/review-requests를 호출한다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(ReviewServiceProperties::class)
class HttpReviewRequestSender(
    restClientBuilder: RestClient.Builder,
    review: ReviewServiceProperties,
) : ReviewRequestSender {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(review.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "review", kid = review.internalToken.kid, base64Key = review.internalToken.key)

    override fun send(reviewRequest: ReviewRequest, snapshotJson: String) {
        try {
            restClient.post()
                .uri("/internal/review-requests")
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ReviewRequestMessage(reviewRequest.id.value, reviewRequest.createdAt, snapshotJson))
                .retrieve()
                .toBodilessEntity()
        } catch (e: RestClientResponseException) {
            // review가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 review의 로그를 찾는다.
            log.error("review가 심사 요청을 받지 않았다. status={}", e.statusCode.value())
            throw ReviewUnavailableException(e)
        } catch (e: RestClientException) {
            // 연결 실패, 타임아웃.
            log.error("review 호출에 실패했다. {}", e.javaClass.simpleName)
            throw ReviewUnavailableException(e)
        }
    }

    // review의 POST /internal/review-requests 요청 본문.
    private class ReviewRequestMessage(
        val reviewRequestId: String,
        val requestedAt: Instant,
        // 이미 JSON으로 굳힌 스냅샷을 그대로 끼워 넣는다. DB에 저장한 것과 글자 하나 다르지 않게 보낸다.
        @get:JsonRawValue val snapshot: String,
    )
}
