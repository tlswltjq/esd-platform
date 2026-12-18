package com.esd.store.domain

import java.time.Instant

// 상품 사본 하나. catalog 상품의 공개 값이다.
data class ProductCopy(
    val productCode: String,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val content: String,
    val price: Long,
    val currency: String,
    // 장르 코드. studio가 모르는 코드를 더했더라도 그대로 답할 수 있게 문자열로 둔다.
    val genres: List<String>,
    val buildVersion: String,
    val firstReleasedAt: Instant,
    val releasedAt: Instant,
)

// 목록의 한 항목. 본문과 영상 주소가 없다.
data class ProductSummary(
    val productCode: String,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val price: Long,
    val currency: String,
    val genres: List<String>,
    val firstReleasedAt: Instant,
)

data class ProductCopyPage(
    val items: List<ProductSummary>,
    val page: Int,
    val size: Int,
    val total: Long,
)

// 검증을 거친 검색 조건(ProductSearchValidator).
data class ProductSearch(
    val page: Int,
    val size: Int,
    // 제목에서 찾을 말. 없으면 null이다.
    val keyword: String?,
    // 모두 가져야 하는 장르. 없으면 빈 목록이다.
    val genres: List<Genre>,
    val sort: ProductSort,
)

enum class ProductSort {
    // 최초 출시 시각의 내림차순. 재출시로는 순서가 바뀌지 않는다.
    NEWEST,
    PRICE_ASC,
    PRICE_DESC,
}

// 그런 상품이 없다.
class ProductNotFoundException : RuntimeException("PRODUCT_NOT_FOUND")

// page, size가 범위 밖이다.
class InvalidPageException : RuntimeException("INVALID_PAGE")

// q, genres, sort가 규칙에 맞지 않는다. 입력값은 담지 않는다.
class InvalidSearchException : RuntimeException("INVALID_SEARCH")
