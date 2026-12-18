package com.esd.order.domain

// catalog에서 읽은 상품의 지금 값 중 주문에 쓰는 것.
data class CatalogProduct(
    val productCode: String,
    val contentVersion: Long,
    val title: String,
    val price: Long,
    val currency: String,
)
