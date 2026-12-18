package com.esd.order.storage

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

    override fun getProduct(productCode: String): CatalogProductBody? {
        val body = try {
            restClient.get()
                .uri("/internal/products/{productCode}", productCode)
                .header(ServiceTokenSigner.HEADER, tokenSigner.sign())
                .retrieve()
                .body(CatalogProductBody::class.java)
        } catch (e: RestClientResponseException) {
            if (e.statusCode.value() == HttpStatus.NOT_FOUND.value()) {
                return null
            }
            // catalog가 거절했다(4xx, 5xx). 본문은 로그에 남기지 않는다. 상태 코드와 traceId로 catalog의 로그를 찾는다.
            log.error("catalog 상품 조회가 거절됐다. status={}", e.statusCode.value())
            throw CatalogCallFailedException(e)
        } catch (e: RestClientException) {
            // 연결 실패, 타임아웃, 읽지 못한 응답 본문(필수 필드 누락 포함).
            log.error("catalog 상품 조회에 실패했다. {}", e.javaClass.simpleName)
            throw CatalogCallFailedException(e)
        }
        if (body == null) {
            log.error("catalog 상품 조회의 응답 본문이 없다.")
            throw CatalogCallFailedException(null)
        }
        // 요청한 상품이 아닌 응답으로 주문을 만들지 않는다.
        if (body.productCode != productCode) {
            log.error("catalog가 요청한 것과 다른 상품을 응답했다.")
            throw CatalogCallFailedException(null)
        }
        return body
    }
}
