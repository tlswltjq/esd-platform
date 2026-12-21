package com.esd.catalog.storage

import com.esd.catalog.domain.ReleaseId
import com.esd.catalog.domain.ReleaseSnapshot
import java.time.Instant
import org.springframework.stereotype.Repository

// Data Access 레이어. 출시 이력의 저장소다. table product_release를 읽고 쓴다. domain 값을 받고 돌려준다.
@Repository
class ProductReleaseRepository(
    private val productReleaseJpaRepository: ProductReleaseJpaRepository,
) {
    // 그 id의 출시가 없을 때만 저장한다. 저장했으면 true, 이미 있으면 false다.
    // insert ... on duplicate key update 한 문장이라 같은 요청이 동시에 와도 하나만 들어간다.
    fun insertIfAbsent(releaseId: ReleaseId, snapshot: ReleaseSnapshot, releasedAt: Instant): Boolean = productReleaseJpaRepository.insertIfAbsent(
        id = releaseId.value,
        projectId = snapshot.projectId,
        productCode = snapshot.productCode,
        contentVersion = snapshot.contentVersion,
        releasedAt = releasedAt,
    ) == 1

    fun exists(releaseId: ReleaseId): Boolean = productReleaseJpaRepository.existsById(releaseId.value)

    fun delete(releaseId: ReleaseId) {
        productReleaseJpaRepository.deleteByReleaseId(releaseId.value)
    }
}
