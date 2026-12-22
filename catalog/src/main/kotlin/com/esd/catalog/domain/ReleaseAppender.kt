package com.esd.catalog.domain

import com.esd.catalog.storage.ProductReleaseRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 출시 이력 저장을 맡는다.
@Component
class ReleaseAppender(
    private val productReleaseRepository: ProductReleaseRepository,
) {
    // 그 id의 출시가 없을 때만 저장한다. 저장했으면 true, 이미 있으면 false다.
    // 같은 요청이 동시에 와도 하나만 들어간다. 늦은 쪽은 앞선 쪽의 트랜잭션이 끝날 때까지 기다렸다가 false를 받는다.
    fun appendIfAbsent(releaseId: ReleaseId, snapshot: ReleaseSnapshot, releasedAt: Instant): Boolean =
        productReleaseRepository.insertIfAbsent(releaseId, snapshot, releasedAt)
}
