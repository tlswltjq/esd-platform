package com.esd.store.domain

import java.time.Instant

// catalog 목록의 한 페이지에서 store가 쓰는 값. 상품마다 코드와 버전이다.
data class CatalogProductPage(
    val versions: List<CatalogProductVersion>,
    // catalog 상품의 전체 수.
    val total: Long,
)

data class CatalogProductVersion(
    val productCode: String,
    val contentVersion: Long,
)

// catalog 상품 하나의 지금 내용. 사본으로 옮길 값이다. 소유자, 프로젝트, 빌드 파일 정보는 옮기지 않는다.
data class CatalogProduct(
    val productCode: String,
    val contentVersion: Long,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val content: String,
    val price: Long,
    val currency: String,
    val genres: List<String>,
    val buildVersion: String,
    val firstReleasedAt: Instant,
    val releasedAt: Instant,
)

// 동기화 한 회차의 결과.
data class SyncResult(
    // catalog 목록에서 읽은 상품 수.
    val scanned: Int,
    // 사본을 넣거나 교체한 상품 수.
    val applied: Int,
)

// catalog 조회에 실패했다. 연결 실패, 타임아웃, 거절, 읽지 못한 응답을 구분하지 않는다.
class CatalogUnavailableException(cause: Throwable) : RuntimeException("CATALOG_UNAVAILABLE", cause)
