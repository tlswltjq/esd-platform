package com.esd.license.domain

// 검증을 거친 목록 조회 조건(PageValidator).
data class PageQuery(
    val page: Int,
    val size: Int,
)

// 보관함의 구매분 하나.
data class StoredPurchase(
    val license: License,
    // 지금 등록할 수 있는가. 같은 게임의 등록된 구매분이 이미 있으면 false다.
    val registrable: Boolean,
)

// 보관함의 한 페이지. total은 그 구매자의 보관함에 있는 구매분 전체 수다.
data class StoragePage(
    val items: List<StoredPurchase>,
    val page: Int,
    val size: Int,
    val total: Long,
)
