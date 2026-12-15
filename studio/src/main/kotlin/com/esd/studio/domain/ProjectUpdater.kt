package com.esd.studio.domain

import com.esd.studio.storage.ProjectRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 바뀐 프로젝트를 저장한다. 바뀔 수 있는 값(스토어 페이지, 현재 빌드, 버전)만 옮겨 적는다.
// ProjectReader.getOwnedForUpdate로 잠근 프로젝트를 같은 트랜잭션 안에서 넘겨받는다.
@Component
class ProjectUpdater(
    private val projectRepository: ProjectRepository,
) {
    fun update(project: Project) {
        val entity = projectRepository.findById(project.id.value).orElseThrow { ProjectNotFoundException() }
        if (entity.contentVersion == project.contentVersion) {
            // 내용이 바뀌지 않았다.
            return
        }
        entity.title = project.storePage.title
        entity.shortDescription = project.storePage.shortDescription
        entity.thumbnailUrl = project.storePage.thumbnailUrl
        entity.videoUrl = project.storePage.videoUrl
        entity.content = project.storePage.content
        entity.price = project.storePage.price
        entity.genres = GenreCodes.join(project.storePage.genres)
        entity.currentBuildId = project.currentBuildId?.value
        entity.contentVersion = project.contentVersion
        entity.updatedAt = Instant.now()
        projectRepository.save(entity)
    }
}
