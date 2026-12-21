package com.esd.store.domain

import com.esd.store.storage.ProductRepository
import org.springframework.stereotype.Component

// Implement 레이어. 사본 조회를 맡는다.
@Component
class ProductReader(
    private val productRepository: ProductRepository,
) {
    // 조건에 맞는 상품의 한 페이지와 전체 수.
    fun search(search: ProductSearch): ProductPage = productRepository.search(search)

    // 그 상품 코드의 사본. 없으면 ProductNotFoundException이다.
    fun get(productCode: String): Product = productRepository.find(productCode) ?: throw ProductNotFoundException()
}
