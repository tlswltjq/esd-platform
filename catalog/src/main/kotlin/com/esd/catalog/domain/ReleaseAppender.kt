package com.esd.catalog.domain

import com.esd.catalog.storage.ReleaseRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 출시 이력 저장을 맡는다.
@Component
class ReleaseAppender(
    private val releaseRepository: ReleaseRepository,
) {
    // 그 id의 출시가 없을 때만 저장한다. 저장했으면 true, 이미 있으면 false다.
    // insert ... on conflict do nothing 한 문장이라 같은 요청이 동시에 와도 하나만 들어간다.
    fun appendIfAbsent(releaseId: ReleaseId, snapshot: ReleaseSnapshot, releasedAt: Instant): Boolean {
        val inserted = releaseRepository.insertIfAbsent(
            id = releaseId.value,
            projectId = snapshot.projectId,
            productCode = snapshot.productCode,
            contentVersion = snapshot.contentVersion,
            releasedAt = releasedAt,
        )
        return inserted == 1
    }
}
