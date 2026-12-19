package com.esd.catalog.domain

import com.esd.catalog.storage.ReleaseRepository
import org.springframework.stereotype.Component

// Implement 레이어. 출시 이력 조회를 맡는다.
@Component
class ReleaseReader(
    private val releaseRepository: ReleaseRepository,
) {
    // 방금 저장했거나 이미 있다고 확인한 출시를 읽는다. 없으면 흐름이 잘못된 것이라 예외다.
    fun get(releaseId: ReleaseId): Release = releaseRepository.find(releaseId) ?: throw IllegalStateException("출시가 없다")
}
