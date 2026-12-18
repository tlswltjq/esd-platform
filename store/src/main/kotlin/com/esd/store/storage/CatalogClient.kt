package com.esd.store.storage

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. catalog 내부 조회 API의 HTTP 클라이언트다.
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

    // GET /internal/products. 최근 출시 순의 한 페이지다. 실패는 모두 CatalogCallFailedException이다.
    fun listProducts(page: Int, size: Int): CatalogProductListBody = call("목록") {
        restClient.get()
            .uri("/internal/products?page={page}&size={size}", page, size)
            .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
            .retrieve()
            .body(CatalogProductListBody::class.java)
    }

    // GET /internal/products/{productCode}. 그 상품이 없으면(404) null이다. 그 밖의 실패는 CatalogCallFailedException이다.
    fun getProduct(productCode: String): CatalogProductBody? = try {
        call("상세") {
            restClient.get()
                .uri("/internal/products/{productCode}", productCode)
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .retrieve()
                .body(CatalogProductBody::class.java)
        }
    } catch (e: CatalogCallFailedException) {
        if (e.status == HttpStatus.NOT_FOUND.value()) null else throw e
    }

    private fun <T : Any> call(what: String, request: () -> T?): T {
        val body = try {
            request()
        } catch (e: RestClientResponseException) {
            // catalog가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 catalog의 로그를 찾는다.
            if (e.statusCode.value() != HttpStatus.NOT_FOUND.value()) {
                log.error("catalog {} 조회가 거절됐다. status={}", what, e.statusCode.value())
            }
            throw CatalogCallFailedException(e, e.statusCode.value())
        } catch (e: RestClientException) {
            // 연결 실패, 타임아웃, 읽지 못한 응답 본문(필수 필드 누락 포함).
            log.error("catalog {} 조회에 실패했다. {}", what, e.javaClass.simpleName)
            throw CatalogCallFailedException(e, null)
        }
        return body ?: run {
            log.error("catalog {} 조회의 응답 본문이 없다.", what)
            throw CatalogCallFailedException(null, null)
        }
    }
}

// catalog 응답에서 store가 쓰는 필드만 읽는다. 필수 필드가 없으면 읽기에 실패한다.
@JsonIgnoreProperties(ignoreUnknown = true)
class CatalogProductListBody(
    val items: List<Item>,
    val total: Long,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    class Item(
        val productCode: String,
        val contentVersion: Long,
    )
}

@JsonIgnoreProperties(ignoreUnknown = true)
class CatalogProductBody(
    val productCode: String,
    val contentVersion: Long,
    val firstReleasedAt: Instant,
    val releasedAt: Instant,
    val snapshot: Snapshot,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    class Snapshot(
        val title: String,
        val shortDescription: String,
        val thumbnailUrl: String?,
        val videoUrl: String?,
        val content: String,
        val price: Long,
        val currency: String,
        val genres: List<String>,
        val buildVersion: String,
    )
}

// catalog 호출에 실패했다. status는 catalog가 응답한 상태 코드이고, 응답을 받지 못했으면 null이다.
class CatalogCallFailedException(cause: Throwable?, val status: Int?) : RuntimeException("CATALOG_CALL_FAILED", cause)
