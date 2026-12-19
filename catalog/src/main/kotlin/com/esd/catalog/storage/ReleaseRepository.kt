package com.esd.catalog.storage

import com.esd.catalog.domain.Release
import com.esd.catalog.domain.ReleaseId
import com.esd.catalog.domain.ReleaseSnapshot
import java.time.Instant
import org.springframework.stereotype.Repository

// Data Access 레이어. 출시 이력의 저장소다. table release를 읽고 쓴다. domain 값을 받고 돌려준다.
@Repository
class ReleaseRepository(
    private val releaseJpaRepository: ReleaseJpaRepository,
) {
    // 그 id의 출시가 없을 때만 저장한다. 저장했으면 true, 이미 있으면 false다.
    // insert ... on conflict do nothing 한 문장이라 같은 요청이 동시에 와도 하나만 들어간다.
    fun insertIfAbsent(releaseId: ReleaseId, snapshot: ReleaseSnapshot, releasedAt: Instant): Boolean = releaseJpaRepository.insertIfAbsent(
        id = releaseId.value,
        projectId = snapshot.projectId,
        productCode = snapshot.productCode,
        contentVersion = snapshot.contentVersion,
        releasedAt = releasedAt,
    ) == 1

    fun find(releaseId: ReleaseId): Release? = releaseJpaRepository.findById(releaseId.value).orElse(null)?.let {
        Release(
            id = ReleaseId(it.releaseId),
            projectId = it.projectId,
            productCode = it.productCode,
            contentVersion = it.contentVersion,
            releasedAt = it.releasedAt,
        )
    }
}
