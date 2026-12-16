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

// Data Access 레이어. review 서비스를 HTTP로 부른다. DB가 아니지만 "밖의 자원에 닿는 곳"이라 리포지토리와 같은 레이어다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(ReviewServiceProperties::class)
class ReviewClient(
    restClientBuilder: RestClient.Builder,
    review: ReviewServiceProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(review.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "review", kid = review.internalToken.kid, base64Key = review.internalToken.key)

    // 심사 요청을 review에 넘긴다. review가 받아 저장했다고 답(2xx)하면 돌아오고, 그 밖에는 모두 ReviewCallFailedException이다.
    // review는 같은 id를 다시 받아도 한 번만 저장하므로, 답을 못 받아 다시 보내도 된다.
    fun sendReviewRequest(reviewRequestId: String, requestedAt: Instant, snapshotJson: String) {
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

// review를 부르는 데 실패했다. 닿지 못함, 시간 초과, 거절을 구분하지 않는다.
class ReviewCallFailedException(cause: Throwable) : RuntimeException("REVIEW_CALL_FAILED", cause)
