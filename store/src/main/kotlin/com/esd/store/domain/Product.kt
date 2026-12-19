package com.esd.store.domain

import java.time.Instant

// store의 상품. catalog 상품의 공개 값을 옮겨 둔 것이고 정본은 catalog다(ProductRefresher).
data class Product(
    val productCode: String,
    // catalog 상품의 버전. 신구는 이 값으로만 판정한다.
    val contentVersion: Long,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val content: String,
    val price: Long,
    val currency: String,
    // 장르 코드. studio가 store의 Genre에 없는 코드를 더했더라도 그대로 답할 수 있게 문자열로 둔다.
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

data class ProductPage(
    val items: List<ProductSummary>,
    val page: Int,
    val size: Int,
    val total: Long,
)
