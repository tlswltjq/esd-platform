package com.esd.studio.domain

import com.esd.studio.storage.BuildStore
import org.springframework.stereotype.Component

// Implement 레이어. 빌드 기록 조회를 맡는다.
@Component
class BuildReader(
    private val buildStore: BuildStore,
) {
    fun existsByVersion(projectId: ProjectId, version: String): Boolean = buildStore.existsByVersion(projectId, version)
}
