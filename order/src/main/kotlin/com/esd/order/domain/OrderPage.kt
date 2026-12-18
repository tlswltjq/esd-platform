package com.esd.order.domain

// 검증을 거친 목록 조회 조건(PageValidator).
data class PageQuery(
    val page: Int,
    val size: Int,
)

// 주문 목록의 한 페이지. total은 그 구매자의 주문 전체 수다.
data class OrderPage(
    val items: List<Order>,
    val page: Int,
    val size: Int,
    val total: Long,
)
