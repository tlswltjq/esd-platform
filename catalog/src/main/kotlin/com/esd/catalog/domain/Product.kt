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

// 목록의 한 페이지. next는 다음 페이지를 읽을 때 after에 넣을 상품 코드다. 더 읽을 것이 없으면 null이다.
data class ProductPage(
    val items: List<Product>,
    val size: Int,
    val next: String?,
)

// 검증을 거친 목록 조회 조건(PageValidator).
// after는 이 상품 코드 뒤부터 읽는다는 뜻이다. 빈 문자열이면 처음부터다.
data class PageQuery(
    val after: String,
    val size: Int,
)

// 그 상품 코드의 상품이 없다.
class ProductNotFoundException : RuntimeException("PRODUCT_NOT_FOUND")

// page나 size가 범위를 벗어났다.
class InvalidPageException : RuntimeException("INVALID_PAGE")
