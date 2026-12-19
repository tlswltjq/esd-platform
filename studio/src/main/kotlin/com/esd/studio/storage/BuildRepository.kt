package com.esd.studio.storage

import com.esd.studio.domain.Build
import com.esd.studio.domain.BuildId
import com.esd.studio.domain.ProjectId
import java.time.Instant
import org.springframework.stereotype.Repository

// Data Access 레이어. 빌드 기록의 저장소다. table build를 읽고 쓴다. domain 값(Build)을 받고 돌려준다.
@Repository
class BuildRepository(
    private val buildJpaRepository: BuildJpaRepository,
) {
    fun append(build: Build, createdAt: Instant) {
        buildJpaRepository.save(
            BuildEntity(
                buildId = build.id.value,
                projectId = build.projectId.value,
                version = build.version,
                fileName = build.fileName,
                fileSize = build.fileSize,
                checksum = build.checksum,
                createdAt = createdAt,
            ),
        )
    }

    fun existsByVersion(projectId: ProjectId, version: String): Boolean = buildJpaRepository.existsByProjectIdAndVersion(projectId.value, version)

    // 없는 id면 null이다.
    fun find(buildId: BuildId): Build? = buildJpaRepository.findById(buildId.value).orElse(null)?.let {
        Build(
            id = buildId,
            projectId = ProjectId(it.projectId),
            version = it.version,
            fileName = it.fileName,
            fileSize = it.fileSize,
            checksum = it.checksum,
        )
    }
}
