package com.esd.studio.domain

import com.esd.studio.storage.BuildRepository
import org.springframework.stereotype.Component

// Implement 레이어. 빌드 기록 조회를 맡는다.
@Component
class BuildReader(
    private val buildRepository: BuildRepository,
) {
    fun existsByVersion(projectId: ProjectId, version: String): Boolean =
        buildRepository.existsByProjectIdAndVersion(projectId.value, version)

    // 없는 id면 null이다.
    fun find(buildId: BuildId): Build? =
        buildRepository.findById(buildId.value).orElse(null)?.let { build ->
            Build(
                id = buildId,
                projectId = ProjectId(build.projectId),
                version = build.version,
                fileName = build.fileName,
                fileSize = build.fileSize,
                checksum = build.checksum,
            )
        }
}
