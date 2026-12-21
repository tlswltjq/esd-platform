package com.esd.studio.domain

import com.esd.studio.storage.BuildRepository
import org.springframework.stereotype.Component

// Implement 레이어. 프로젝트에 같은 버전의 빌드가 이미 있는지 확인한다.
@Component
class DuplicateBuildVersionChecker(
    private val buildRepository: BuildRepository,
) {
    // 그 프로젝트에 그 버전의 빌드가 이미 있으면 DuplicateBuildVersionException이다.
    fun check(projectId: ProjectId, version: String) {
        if (buildRepository.existsByVersion(projectId, version)) {
            throw DuplicateBuildVersionException()
        }
    }
}
