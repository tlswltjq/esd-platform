package com.esd.order.domain

// 주문 요청의 값. OrderRequestValidator를 통과한 뒤의 모양이다.
data class OrderRequest(
    // 소문자 UUID.
    val requestId: String,
    val productCode: String,
    // 구매자가 본 상품의 버전과 가격. catalog의 지금 값과 같아야 주문이 된다.
    val contentVersion: Long,
    val amount: Long,
)
