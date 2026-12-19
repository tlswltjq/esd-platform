package com.esd.store.domain

import com.esd.store.storage.ProductRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 정본보다 뒤처진 사본을 새로 고친다(refresh).
@Component
class ProductRefresher(
    private val productReader: ProductReader,
    private val catalogProductReader: CatalogProductReader,
    private val productRepository: ProductRepository,
) {
    // catalog의 버전 목록에서 사본이 없거나 버전이 낮은 상품만 상세를 받아 반영한다. 반영한 수를 돌려준다.
    fun refresh(versions: List<CatalogProductVersion>): Int {
        var applied = 0
        for (productCode in productReader.findStale(versions)) {
            // 목록과 상세 사이에 catalog에서 사라진 상품은 건너뛴다.
            val product = catalogProductReader.find(productCode) ?: continue
            // 사본이 없으면 넣고, 더 높은 버전이면 교체한다. 같거나 낮은 버전이면 그대로 둔다(그 사이 다른 회차가 반영했다).
            // DB(timestamptz)는 마이크로초까지 담는다.
            if (productRepository.upsertIfNewer(product, Instant.now().truncatedTo(ChronoUnit.MICROS))) {
                applied++
            }
        }
        return applied
    }
}
