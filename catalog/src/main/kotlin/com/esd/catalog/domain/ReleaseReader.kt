package com.esd.catalog.domain

import com.esd.catalog.storage.ReleaseRepository
import org.springframework.stereotype.Component

// Implement 레이어. 출시 이력 조회를 맡는다.
@Component
class ReleaseReader(
    private val releaseRepository: ReleaseRepository,
) {
    // 그 출시 요청을 이미 받아 출시 이력으로 저장했는가.
    fun exists(releaseId: ReleaseId): Boolean = releaseRepository.exists(releaseId)
}
