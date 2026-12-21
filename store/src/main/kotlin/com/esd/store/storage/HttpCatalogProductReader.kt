package com.esd.store.storage

import com.esd.store.domain.CatalogProduct
import com.esd.store.domain.CatalogProductPage
import com.esd.store.domain.CatalogProductReader
import com.esd.store.domain.CatalogProductVersion
import com.esd.store.domain.CatalogUnavailableException
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Clock
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClientResponseException

// Data Access 레이어. CatalogProductReader의 HTTP 구현이다. catalog의 내부 조회 API를 호출한다.
// RestClient.Builder는 Spring Boot가 만든 것을 쓴다. 타임아웃 설정(application.yml)과 traceId 전파가 거기에 들어 있다.
@Component
@EnableConfigurationProperties(CatalogServiceProperties::class)
class HttpCatalogProductReader(
    restClientBuilder: RestClient.Builder,
    catalog: CatalogServiceProperties,
    clock: Clock,
) : CatalogProductReader {
    private val log = LoggerFactory.getLogger(javaClass)
    private val restClient: RestClient = restClientBuilder.baseUrl(catalog.url).build()
    private val tokenSigner = ServiceTokenSigner(audience = "catalog", kid = catalog.internalToken.kid, base64Key = catalog.internalToken.key, clock = clock)

    // GET /internal/products
    override fun readPage(after: String?, size: Int): CatalogProductPage {
        val body = call("목록") {
            restClient.get()
                .uri("/internal/products?after={after}&size={size}", after.orEmpty(), size)
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .retrieve()
                .body(ProductListBody::class.java)
        } ?: throw CatalogUnavailableException(null)
        return CatalogProductPage(body.items.map { CatalogProductVersion(it.productCode, it.contentVersion) }, body.next)
    }

    // GET /internal/products/{productCode}
    override fun find(productCode: String): CatalogProduct? {
        val body = call("상세", notFoundAsNull = true) {
            restClient.get()
                .uri("/internal/products/{productCode}", productCode)
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .retrieve()
                .body(ProductBody::class.java)
        } ?: return null
        return CatalogProduct(
            productCode = body.productCode,
            contentVersion = body.contentVersion,
            title = body.snapshot.title,
            shortDescription = body.snapshot.shortDescription,
            thumbnailUrl = body.snapshot.thumbnailUrl,
            videoUrl = body.snapshot.videoUrl,
            content = body.snapshot.content,
            price = body.snapshot.price,
            currency = body.snapshot.currency,
            genres = body.snapshot.genres,
            buildVersion = body.snapshot.buildVersion,
            firstReleasedAt = body.firstReleasedAt,
            releasedAt = body.releasedAt,
        )
    }

    // null은 notFoundAsNull일 때의 404뿐이다. 그 밖의 실패는 모두 CatalogUnavailableException이다.
    private fun <T : Any> call(what: String, notFoundAsNull: Boolean = false, request: () -> T?): T? {
        val body = try {
            request()
        } catch (e: RestClientResponseException) {
            if (notFoundAsNull && e.statusCode.value() == HttpStatus.NOT_FOUND.value()) {
                return null
            }
            // catalog가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 catalog의 로그를 찾는다.
            log.error("catalog {} 조회가 거절됐다. status={}", what, e.statusCode.value())
            throw CatalogUnavailableException(e)
        } catch (e: RestClientException) {
            // 연결 실패, 타임아웃, 읽지 못한 응답 본문(필수 필드 누락 포함).
            log.error("catalog {} 조회에 실패했다. {}", what, e.javaClass.simpleName)
            throw CatalogUnavailableException(e)
        }
        return body ?: run {
            log.error("catalog {} 조회의 응답 본문이 없다.", what)
            throw CatalogUnavailableException(null)
        }
    }

    // catalog 응답에서 store가 쓰는 필드만 읽는다. 필수 필드가 없으면 읽기에 실패한다.
    @JsonIgnoreProperties(ignoreUnknown = true)
    private class ProductListBody(
        val items: List<Item>,
        val next: String?,
    ) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        class Item(
            val productCode: String,
            val contentVersion: Long,
        )
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private class ProductBody(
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
}
