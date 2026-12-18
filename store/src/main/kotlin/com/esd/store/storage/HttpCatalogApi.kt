package com.esd.store.storage

import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.http.HttpStatus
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

    override fun listProducts(page: Int, size: Int): CatalogProductListBody = call("목록") {
        restClient.get()
            .uri("/internal/products?page={page}&size={size}", page, size)
            .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
            .retrieve()
            .body(CatalogProductListBody::class.java)
    }

    override fun getProduct(productCode: String): CatalogProductBody? = try {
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
