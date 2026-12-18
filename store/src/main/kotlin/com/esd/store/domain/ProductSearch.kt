package com.esd.store.domain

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
