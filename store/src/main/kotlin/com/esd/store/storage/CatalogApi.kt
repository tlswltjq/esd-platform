package com.esd.store.storage

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant

// Data Access 레이어. catalog 서비스의 내부 조회 API를 호출한다.
// 다른 서비스를 호출하는 곳이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 HttpCatalogApi다.
interface CatalogApi {
    // GET /internal/products. 최근 출시 순의 한 페이지다. 실패는 모두 CatalogCallFailedException이다.
    fun listProducts(page: Int, size: Int): CatalogProductListBody

    // GET /internal/products/{productCode}. 그 상품이 없으면(404) null이다. 그 밖의 실패는 CatalogCallFailedException이다.
    fun getProduct(productCode: String): CatalogProductBody?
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
