package com.esd.store.domain

import com.esd.store.storage.StoreProductRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. catalog 상품을 사본에 반영한다.
@Component
class ProductCopyUpdater(
    private val storeProductRepository: StoreProductRepository,
) {
    // 사본이 없으면 넣고, 더 높은 버전이면 교체한다. 반영했으면 true다.
    // 같거나 낮은 버전이면 사본을 그대로 두고 false다.
    fun apply(product: CatalogProduct): Boolean {
        val changed = storeProductRepository.upsertIfNewer(
            productCode = product.productCode,
            contentVersion = product.contentVersion,
            title = product.title,
            shortDescription = product.shortDescription,
            thumbnailUrl = product.thumbnailUrl,
            videoUrl = product.videoUrl,
            content = product.content,
            price = product.price,
            currency = product.currency,
            genres = product.genres.joinToString(","),
            buildVersion = product.buildVersion,
            firstReleasedAt = product.firstReleasedAt,
            releasedAt = product.releasedAt,
            // DB(timestamptz)는 마이크로초까지 담는다.
            syncedAt = Instant.now().truncatedTo(ChronoUnit.MICROS),
        )
        return changed == 1
    }
}
