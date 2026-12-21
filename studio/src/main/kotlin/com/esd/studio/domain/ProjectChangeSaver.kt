package com.esd.studio.domain

import com.esd.studio.storage.ProjectRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 프로젝트의 바뀐 내용을 저장한다(change = 바뀐 것, save = 저장하다).
// 바뀔 수 있는 값(스토어 페이지, 현재 빌드, 버전)만 저장된다.
// ProjectReader.getOwnedForUpdate로 잠근 프로젝트를 같은 트랜잭션 안에서 넘겨받는다.
@Component
class ProjectChangeSaver(
    private val projectRepository: ProjectRepository,
    private val clock: Clock,
) {
    // 내용이 바뀌면 버전이 오른다. 저장된 버전과 같으면 바뀐 것이 없으므로 저장하지 않고, 고친 시각도 그대로 둔다.
    fun saveIfChanged(project: Project) {
        val stored = projectRepository.find(project.id) ?: throw ProjectNotFoundException()
        if (stored.contentVersion == project.contentVersion) {
            return
        }
        projectRepository.update(project, Instant.now(clock))
    }
}
