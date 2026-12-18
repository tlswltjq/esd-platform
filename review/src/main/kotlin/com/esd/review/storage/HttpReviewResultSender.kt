package com.esd.review.storage

import com.esd.review.domain.Review
import com.esd.review.domain.ReviewResultSender
import com.esd.review.domain.StudioUnavailableException
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. ReviewResultSender의 HTTP 구현이다. studio의 POST /internal/review-results를 호출한다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(StudioServiceProperties::class)
class HttpReviewResultSender(
    restClientBuilder: RestClient.Builder,
    studio: StudioServiceProperties,
) : ReviewResultSender {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(studio.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "studio", kid = studio.internalToken.kid, base64Key = studio.internalToken.key)

    override fun send(review: Review) {
        val decision = review.decision ?: throw IllegalStateException("판정이 없는 심사는 알리지 않는다")
        try {
            restClient.post()
                .uri("/internal/review-results")
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ReviewResultMessage(review.id.value, review.status.name, decision.decidedAt, decision.rejectionReason))
                .retrieve()
                .toBodilessEntity()
        } catch (e: RestClientResponseException) {
            // studio가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 studio의 로그를 찾는다.
            log.error("studio가 심사 결과를 받지 않았다. status={}", e.statusCode.value())
            throw StudioUnavailableException(e)
        } catch (e: RestClientException) {
            // 연결 실패, 타임아웃.
            log.error("studio 호출에 실패했다. {}", e.javaClass.simpleName)
            throw StudioUnavailableException(e)
        }
    }

    // studio의 POST /internal/review-results 요청 본문.
    private class ReviewResultMessage(
        val reviewRequestId: String,
        val status: String,
        val decidedAt: Instant,
        val rejectionReason: String?,
    )
}
