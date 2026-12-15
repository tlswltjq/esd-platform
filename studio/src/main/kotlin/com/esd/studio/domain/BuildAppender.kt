package com.esd.studio.domain

import com.esd.studio.storage.BuildEntity
import com.esd.studio.storage.BuildRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 빌드 기록 저장을 맡는다.
@Component
class BuildAppender(
    private val buildRepository: BuildRepository,
) {
    fun append(projectId: ProjectId, build: NewBuild): Build {
        val buildId = BuildId.generate()
        buildRepository.save(
            BuildEntity(
                buildId = buildId.value,
                projectId = projectId.value,
                version = build.version,
                fileName = build.fileName,
                fileSize = build.fileSize,
                checksum = build.checksum,
                createdAt = Instant.now(),
            ),
        )
        return Build(buildId, projectId, build.version, build.fileName, build.fileSize, build.checksum)
    }
}
