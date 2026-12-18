package com.esd.studio.storage

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonRawValue
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. CatalogApi의 HTTP 구현이다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(CatalogServiceProperties::class)
class HttpCatalogApi(
    restClientBuilder: RestClient.Builder,
    catalog: CatalogServiceProperties,
) : CatalogApi {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(catalog.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "catalog", kid = catalog.internalToken.kid, base64Key = catalog.internalToken.key)

    override fun sendRelease(releaseRequestId: String, snapshotJson: String): Instant {
        val answer = try {
            restClient.post()
                .uri("/internal/releases")
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ReleaseMessage(releaseRequestId, snapshotJson))
                .retrieve()
                .body(ReleaseAnswer::class.java)
        } catch (e: RestClientResponseException) {
            // catalog가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 catalog의 로그를 찾는다.
            log.error("catalog가 출시 요청을 받지 않았다. status={}", e.statusCode.value())
            throw CatalogCallFailedException(e)
        } catch (e: RestClientException) {
            // 닿지 못했거나, 시간 안에 응답이 없거나, 응답 본문을 읽지 못했다.
            log.error("catalog 호출에 실패했다. {}", e.javaClass.simpleName)
            throw CatalogCallFailedException(e)
        }
        return answer?.releasedAt ?: run {
            log.error("catalog의 응답에 releasedAt이 없다.")
            throw CatalogCallFailedException(null)
        }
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
