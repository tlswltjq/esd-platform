package com.esd.review.storage

import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. studio 서비스를 HTTP로 부른다. DB가 아니지만 "밖의 자원에 닿는 곳"이라 리포지토리와 같은 레이어다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(StudioServiceProperties::class)
class StudioClient(
    restClientBuilder: RestClient.Builder,
    studio: StudioServiceProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(studio.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "studio", kid = studio.internalToken.kid, base64Key = studio.internalToken.key)

    // 심사 결과를 studio에 알린다. studio가 받아 적었다고 답(2xx)하면 돌아오고, 그 밖에는 모두 StudioCallFailedException이다.
    // studio는 같은 결과를 다시 받아도 한 번만 적으므로, 답을 못 받아 다시 보내도 된다.
    fun sendReviewResult(reviewRequestId: String, status: String, decidedAt: Instant, rejectionReason: String?) {
        try {
            restClient.post()
                .uri("/internal/review-results")
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ReviewResultMessage(reviewRequestId, status, decidedAt, rejectionReason))
                .retrieve()
                .toBodilessEntity()
        } catch (e: RestClientResponseException) {
            // studio가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 studio의 로그를 찾는다.
            log.error("studio가 심사 결과를 받지 않았다. status={}", e.statusCode.value())
            throw StudioCallFailedException(e)
        } catch (e: RestClientException) {
            // 닿지 못했거나 시간 안에 답이 없다.
            log.error("studio에 닿지 못했다. {}", e.javaClass.simpleName)
            throw StudioCallFailedException(e)
        }
    }

    // studio의 POST /internal/review-results가 받는 본문.
    private class ReviewResultMessage(
        val reviewRequestId: String,
        val status: String,
        val decidedAt: Instant,
        val rejectionReason: String?,
    )
}

// studio를 부르는 데 실패했다. 닿지 못함, 시간 초과, 거절을 구분하지 않는다.
class StudioCallFailedException(cause: Throwable) : RuntimeException("STUDIO_CALL_FAILED", cause)
