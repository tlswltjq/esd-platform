package com.esd.studio.domain

import com.esd.studio.storage.ProjectRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 새 프로젝트 저장을 맡는다.
@Component
class ProjectAppender(
    private val projectRepository: ProjectRepository,
    private val clock: Clock,
) {
    // 중복 확인을 동시에 통과한 요청은 저장할 때 걸린다. DuplicateProductCodeException이다.
    fun append(project: Project): Project {
        projectRepository.append(project, Instant.now(clock))
        return project
    }
}
