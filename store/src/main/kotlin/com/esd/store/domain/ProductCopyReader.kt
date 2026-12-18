package com.esd.store.domain

import com.esd.store.storage.StoreProductRepository
import org.springframework.stereotype.Component

// Implement 레이어. 사본 조회를 맡는다.
@Component
class ProductCopyReader(
    private val storeProductRepository: StoreProductRepository,
) {
    // catalog의 버전 목록에서 사본이 없거나 사본보다 버전이 높은 상품의 코드만 고른다.
    fun findStale(versions: List<CatalogProductVersion>): List<String> {
        if (versions.isEmpty()) {
            return emptyList()
        }
        val copied: Map<String, Long> = storeProductRepository.findVersions(versions.map { it.productCode })
            .associate { it.productCode to it.contentVersion }
        return versions.filter { (copied[it.productCode] ?: 0L) < it.contentVersion }.map { it.productCode }
    }
}
