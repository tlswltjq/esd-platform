package com.esd.order.storage

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

// Data Access 레이어. catalog 서비스의 내부 조회 API를 호출한다.
// 다른 서비스를 호출하는 곳이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 HttpCatalogApi다.
interface CatalogApi {
    // GET /internal/products/{productCode}. 그 상품이 없으면(404) null이다. 그 밖의 실패는 CatalogCallFailedException이다.
    fun getProduct(productCode: String): CatalogProductBody?
}

// catalog 응답에서 order가 쓰는 필드만 읽는다. 필수 필드가 없으면 읽기에 실패한다.
@JsonIgnoreProperties(ignoreUnknown = true)
class CatalogProductBody(
    val productCode: String,
    val contentVersion: Long,
    val snapshot: Snapshot,
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    class Snapshot(
        val title: String,
        val price: Long,
        val currency: String,
    )
}

// catalog 호출에 실패했다.
class CatalogCallFailedException(cause: Throwable?) : RuntimeException("CATALOG_CALL_FAILED", cause)
