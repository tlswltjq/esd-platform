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

// Data Access 레이어. catalog 서비스의 내부 API를 호출한다. 구조는 ReviewClient와 같다.
@Component
@EnableConfigurationProperties(CatalogServiceProperties::class)
class CatalogClient(
    restClientBuilder: RestClient.Builder,
    catalog: CatalogServiceProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(catalog.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "catalog", kid = catalog.internalToken.kid, base64Key = catalog.internalToken.key)

    // 출시를 catalog에 요청하고, catalog가 저장한 출시 시각을 돌려준다. 2xx가 아니거나 응답을 읽지 못하면 CatalogCallFailedException이다.
    // catalog는 출시 요청 id로 멱등 처리하므로 재시도해도 된다.
    fun sendRelease(releaseRequestId: String, snapshotJson: String): Instant {
        try {
            val released = restClient.post()
                .uri("/internal/releases")
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ReleaseMessage(releaseRequestId, snapshotJson))
                .retrieve()
                .body(ReleasedMessage::class.java)
            return released?.releasedAt ?: throw CatalogCallFailedException(IllegalStateException("응답 본문이 없다"))
        } catch (e: RestClientResponseException) {
            // catalog가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다.
            log.error("catalog가 출시를 받지 않았다. status={}", e.statusCode.value())
            throw CatalogCallFailedException(e)
        } catch (e: RestClientException) {
            // 연결 실패, 타임아웃, 응답 파싱 실패.
            log.error("catalog 호출에 실패했다. {}", e.javaClass.simpleName)
            throw CatalogCallFailedException(e)
        }
    }

    // catalog의 POST /internal/releases 요청 본문.
    private class ReleaseMessage(
        val releaseRequestId: String,
        // 심사 요청에 저장한 스냅샷(JSON)을 그대로 넣는다. 심사자가 승인한 내용과 같은 값을 보낸다.
        @get:JsonRawValue val snapshot: String,
    )

    // 응답에서 쓰는 필드만 읽는다.
    private class ReleasedMessage(
        val releasedAt: Instant,
    )
}

// catalog 호출에 실패했다. 연결 실패, 타임아웃, 거절을 구분하지 않는다.
class CatalogCallFailedException(cause: Throwable) : RuntimeException("CATALOG_CALL_FAILED", cause)
