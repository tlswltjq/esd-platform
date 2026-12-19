package com.esd.catalog.domain

import com.esd.catalog.storage.ProductRepository
import org.springframework.stereotype.Component

// Implement 레이어. 상품 조회를 맡는다.
@Component
class ProductReader(
    private val productRepository: ProductRepository,
) {
    // 상품 하나를 스냅샷과 함께 읽는다. 없으면 ProductNotFoundException이다.
    fun getDetail(productCode: String): ProductDetail = productRepository.findDetail(productCode) ?: throw ProductNotFoundException()

    // 최근 출시 순으로 한 페이지 읽는다.
    fun findPage(query: PageQuery): ProductPage = productRepository.findPage(query)
}
