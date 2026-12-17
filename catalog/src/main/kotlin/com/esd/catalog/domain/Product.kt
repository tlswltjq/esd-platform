package com.esd.catalog.domain

import java.time.Instant

// 상품 하나. 상품 코드마다 하나이고, 내용은 가장 높은 버전의 출시다.
data class Product(
    val productCode: String,
    val projectId: String,
    val ownerId: String,
    val title: String,
    val contentVersion: Long,
    val firstReleasedAt: Instant,
    // 지금 내용을 출시한 시각.
    val releasedAt: Instant,
)

// 스냅샷까지 읽은 상품 하나.
data class ProductDetail(
    val product: Product,
    val snapshot: ReleaseSnapshot,
)

// 목록의 한 페이지. total은 전체 수다.
data class ProductPage(
    val items: List<Product>,
    val page: Int,
    val size: Int,
    val total: Long,
)

// 검증을 거친 목록 조회 조건(PageValidator).
data class PageQuery(
    val page: Int,
    val size: Int,
)

// 그 상품 코드의 상품이 없다.
class ProductNotFoundException : RuntimeException("PRODUCT_NOT_FOUND")

// page나 size가 범위를 벗어났다.
class InvalidPageException : RuntimeException("INVALID_PAGE")
