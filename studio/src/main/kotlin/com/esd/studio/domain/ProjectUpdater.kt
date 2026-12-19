package com.esd.studio.domain

import com.esd.studio.storage.ProjectRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 바뀐 프로젝트를 저장한다. 바뀔 수 있는 값(스토어 페이지, 현재 빌드, 버전)만 저장된다.
// ProjectReader.getOwnedForUpdate로 잠근 프로젝트를 같은 트랜잭션 안에서 넘겨받는다.
@Component
class ProjectUpdater(
    private val projectRepository: ProjectRepository,
    private val clock: Clock,
) {
    fun update(project: Project) {
        val stored = projectRepository.find(project.id) ?: throw ProjectNotFoundException()
        if (stored.contentVersion == project.contentVersion) {
            // 내용이 바뀌지 않았다.
            return
        }
        projectRepository.update(project, Instant.now(clock))
    }
}
