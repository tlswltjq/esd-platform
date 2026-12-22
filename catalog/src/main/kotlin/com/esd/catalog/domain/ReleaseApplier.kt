package com.esd.catalog.domain

import com.esd.catalog.storage.ProductRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 출시한 내용을 상품에 반영한다. 상품은 상품 코드마다 하나다.
@Component
class ReleaseApplier(
    private val productRepository: ProductRepository,
) {
    // 상품 코드가 처음이면 상품을 만들고, 같은 프로젝트의 더 높은 버전이면 내용을 교체한다.
    // 같거나 낮은 버전이면 상품을 그대로 둔다(늦게 도착한 이전 출시, 다시 온 같은 출시).
    // 반영했거나 그대로 둬도 되면 true다. 다른 프로젝트가 쓰는 상품 코드면 false이고 상품을 건드리지 않는다.
    fun apply(snapshot: ReleaseSnapshot, releasedAt: Instant): Boolean {
        if (productRepository.upsertIfNewer(snapshot, releasedAt)) {
            return true
        }
        // REPEATABLE READ에서도 이 조회는 최신을 본다. 이 transaction의 첫 일반 조회이고(앞은 모두 쓰기다),
        // 위의 upsert가 겹친 행의 잠금을 얻은 뒤라 먼저 넣은 쪽의 commit이 끝나 있다.
        val existing = productRepository.find(snapshot.productCode) ?: throw IllegalStateException("상품이 없다")
        return existing.projectId == snapshot.projectId
    }
}
