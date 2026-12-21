package com.esd.store.domain

import com.esd.store.storage.ProductRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 정본보다 뒤처진 사본을 새로 고친다(refresh).
@Component
class ProductRefresher(
    private val catalogProductReader: CatalogProductReader,
    private val productRepository: ProductRepository,
    private val clock: Clock,
) {
    // 넘겨받은 페이지를 차례로 반영하고, 읽은 수와 반영한 수를 돌려준다.
    // 페이지는 하나를 다 반영한 뒤에 다음 것을 읽는다(Sequence).
    fun refreshAll(pages: Sequence<CatalogProductPage>): SyncResult {
        var scanned = 0
        var applied = 0
        for (page in pages) {
            scanned += page.versions.size
            applied += refresh(page.versions)
        }
        return SyncResult(scanned, applied)
    }

    // catalog의 버전 목록에서 사본이 없거나 버전이 낮은 상품만 상세를 받아 반영한다. 반영한 수를 돌려준다.
    private fun refresh(versions: List<CatalogProductVersion>): Int {
        var applied = 0
        for (productCode in findStale(versions)) {
            // 목록과 상세 사이에 catalog에서 사라진 상품은 건너뛴다.
            val product = catalogProductReader.find(productCode) ?: continue
            // 사본이 없으면 넣고, 더 높은 버전이면 교체한다. 같거나 낮은 버전이면 그대로 둔다(그 사이 다른 회차가 반영했다).
            // DB(timestamptz)는 마이크로초까지 담는다.
            if (productRepository.upsertIfNewer(product, Instant.now(clock))) {
                applied++
            }
        }
        return applied
    }

    // catalog의 버전 목록에서 사본이 없거나 사본보다 버전이 낮은 상품의 코드만 고른다.
    private fun findStale(versions: List<CatalogProductVersion>): List<String> {
        if (versions.isEmpty()) {
            return emptyList()
        }
        val copied = productRepository.findVersions(versions.map { it.productCode })
        return versions.filter { (copied[it.productCode] ?: 0L) < it.contentVersion }.map { it.productCode }
    }
}
