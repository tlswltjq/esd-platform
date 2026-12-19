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

    // 그 상품 코드의 사본. 없으면 null이다.
    fun find(productCode: String): Product? = productRepository.find(productCode)

    // catalog의 버전 목록에서 사본이 없거나 사본보다 버전이 높은 상품의 코드만 고른다.
    fun findStale(versions: List<CatalogProductVersion>): List<String> {
        if (versions.isEmpty()) {
            return emptyList()
        }
        val copied = productRepository.findVersions(versions.map { it.productCode })
        return versions.filter { (copied[it.productCode] ?: 0L) < it.contentVersion }.map { it.productCode }
    }
}
