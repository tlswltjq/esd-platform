package com.esd.catalog.domain

import com.esd.catalog.storage.ProductRepository
import java.time.Instant
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Implement 레이어. 출시한 내용을 상품에 반영한다. 상품은 상품 코드마다 하나다.
@Component
class ProductUpdater(
    private val productRepository: ProductRepository,
    private val jsonMapper: JsonMapper,
) {
    // 상품 코드가 처음이면 상품을 만들고, 같은 프로젝트의 더 높은 버전이면 내용을 교체한다.
    // 같거나 낮은 버전이면 상품을 그대로 둔다(늦게 도착한 이전 출시).
    // 다른 프로젝트의 상품 코드면 ProductCodeTakenException이다.
    fun apply(snapshot: ReleaseSnapshot, releasedAt: Instant) {
        val changed = productRepository.upsertIfNewer(
            productCode = snapshot.productCode,
            projectId = snapshot.projectId,
            ownerId = snapshot.ownerId,
            contentVersion = snapshot.contentVersion,
            title = snapshot.title,
            snapshot = jsonMapper.writeValueAsString(snapshot),
            releasedAt = releasedAt,
        )
        if (changed == 0) {
            val existing = productRepository.findById(snapshot.productCode).orElseThrow { IllegalStateException("상품이 없다") }
            if (existing.projectId != snapshot.projectId) {
                throw ProductCodeTakenException()
            }
        }
    }
}
