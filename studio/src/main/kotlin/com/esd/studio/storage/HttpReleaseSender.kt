package com.esd.studio.storage

import com.esd.studio.domain.CatalogUnavailableException
import com.esd.studio.domain.ReleaseRequestId
import com.esd.studio.domain.ReleaseSender
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonRawValue
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. ReleaseSender의 HTTP 구현이다. catalog의 POST /internal/releases를 호출한다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(CatalogServiceProperties::class)
class HttpReleaseSender(
    restClientBuilder: RestClient.Builder,
    catalog: CatalogServiceProperties,
) : ReleaseSender {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(catalog.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "catalog", kid = catalog.internalToken.kid, base64Key = catalog.internalToken.key)

    // 2xx와 releasedAt이 있는 본문이 아니면 모두 CatalogUnavailableException이다.
    override fun send(releaseRequestId: ReleaseRequestId, snapshotJson: String): Instant {
        val answer = try {
            restClient.post()
                .uri("/internal/releases")
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ReleaseMessage(releaseRequestId.value, snapshotJson))
                .retrieve()
                .body(ReleaseAnswer::class.java)
        } catch (e: RestClientResponseException) {
            // catalog가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 catalog의 로그를 찾는다.
            log.error("catalog가 출시 요청을 받지 않았다. status={}", e.statusCode.value())
            throw CatalogUnavailableException(e)
        } catch (e: RestClientException) {
            // 연결 실패, 타임아웃, 읽지 못한 응답 본문.
            log.error("catalog 호출에 실패했다. {}", e.javaClass.simpleName)
            throw CatalogUnavailableException(e)
        }
        val releasedAt = answer?.releasedAt ?: run {
            log.error("catalog의 응답에 releasedAt이 없다.")
            throw CatalogUnavailableException(null)
        }
        // DB(timestamptz)는 마이크로초까지 담는다.
        return releasedAt.truncatedTo(ChronoUnit.MICROS)
    }

    // catalog의 POST /internal/releases 요청 본문.
    private class ReleaseMessage(
        val releaseRequestId: String,
        // 승인된 심사 요청의 스냅샷(JSON)을 그대로 끼워 넣는다. 심사한 내용과 글자 하나 다르지 않게 보낸다.
        @get:JsonRawValue val snapshot: String,
    )

    // catalog의 응답에서 쓰는 값만 읽는다.
    @JsonIgnoreProperties(ignoreUnknown = true)
    private class ReleaseAnswer(
        val releasedAt: Instant? = null,
    )
}
