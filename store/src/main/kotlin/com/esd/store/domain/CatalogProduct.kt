package com.esd.store.domain

import java.time.Instant

// catalog 목록의 한 페이지에서 store가 쓰는 값. 상품마다 코드와 버전이다.
data class CatalogProductPage(
    val versions: List<CatalogProductVersion>,
    // 다음 페이지를 읽을 때 넘길 값. 더 읽을 것이 없으면 null이다.
    val next: String?,
)

data class CatalogProductVersion(
    val productCode: String,
    val contentVersion: Long,
)

// catalog에서 읽은 상품 하나의 지금 내용. store의 Product로 옮길 입력이다(ProductRefresher).
// 소유자, 프로젝트, 빌드 파일 정보는 읽지 않는다.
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
