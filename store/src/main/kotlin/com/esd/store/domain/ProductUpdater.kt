package com.esd.store.domain

import com.esd.store.storage.ProductStore
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. catalog 상품을 사본에 반영한다.
@Component
class ProductUpdater(
    private val productStore: ProductStore,
) {
    // 사본이 없으면 넣고, 더 높은 버전이면 교체한다. 반영했으면 true다.
    // 같거나 낮은 버전이면 사본을 그대로 두고 false다.
    // DB(timestamptz)는 마이크로초까지 담는다.
    fun apply(product: CatalogProduct): Boolean = productStore.upsertIfNewer(product, Instant.now().truncatedTo(ChronoUnit.MICROS))
}
