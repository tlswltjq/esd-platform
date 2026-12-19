package com.esd.studio.domain

import com.esd.studio.storage.BuildRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 빌드 기록 저장을 맡는다. 빌드 id를 만들어 붙인다.
@Component
class BuildAppender(
    private val buildRepository: BuildRepository,
    private val clock: Clock,
) {
    fun append(projectId: ProjectId, build: NewBuild): Build {
        val appended = Build(BuildId.generate(), projectId, build.version, build.fileName, build.fileSize, build.checksum)
        buildRepository.append(appended, Instant.now(clock))
        return appended
    }
}
