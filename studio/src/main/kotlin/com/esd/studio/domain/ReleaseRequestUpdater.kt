package com.esd.studio.domain

import com.esd.studio.storage.ReleaseRequestRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 출시 요청의 상태를 바꾼다. REQUESTED인 요청만 바꾼다. 이미 끝난 요청은 그대로 둔다.
@Component
class ReleaseRequestUpdater(
    private val releaseRequestRepository: ReleaseRequestRepository,
) {
    // catalog가 출시를 저장했다. releasedAt은 catalog가 정한 값이다.
    fun complete(releaseRequestId: ReleaseRequestId, releasedAt: Instant) {
        val entity = releaseRequestRepository.findById(releaseRequestId.value).orElseThrow { IllegalStateException("출시 요청이 없다") }
        if (entity.status == ReleaseStatus.REQUESTED.name) {
            entity.status = ReleaseStatus.COMPLETED.name
            entity.releasedAt = releasedAt
        }
    }

    // catalog가 거절했다. 다시 전달하지 않으므로 FAILED로 끝낸다.
    fun fail(releaseRequestId: ReleaseRequestId) {
        val entity = releaseRequestRepository.findById(releaseRequestId.value).orElseThrow { IllegalStateException("출시 요청이 없다") }
        if (entity.status == ReleaseStatus.REQUESTED.name) {
            entity.status = ReleaseStatus.FAILED.name
        }
    }
}
