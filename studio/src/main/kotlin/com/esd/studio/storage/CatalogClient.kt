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

// Data Access 레이어. catalog 서비스의 HTTP 클라이언트다. ReviewClient와 같은 구조다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(CatalogServiceProperties::class)
class CatalogClient(
    restClientBuilder: RestClient.Builder,
    catalog: CatalogServiceProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(catalog.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "catalog", kid = catalog.internalToken.kid, base64Key = catalog.internalToken.key)

    // 출시 요청을 catalog에 넘기고, catalog가 저장한 출시의 releasedAt을 돌려준다.
    // 2xx와 releasedAt이 있는 본문이 아니면 모두 CatalogCallFailedException이다.
    // catalog는 출시 요청 id에 멱등하다.
    fun sendRelease(releaseRequestId: String, snapshotJson: String): Instant {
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

// catalog 호출에 실패했다. 닿지 못함, 시간 초과, 거절, 읽지 못한 응답을 구분하지 않는다.
class CatalogCallFailedException(cause: Throwable?) : RuntimeException("CATALOG_CALL_FAILED", cause)
