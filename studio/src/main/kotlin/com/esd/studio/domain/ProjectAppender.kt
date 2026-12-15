package com.esd.studio.domain

import com.esd.studio.storage.ProjectEntity
import com.esd.studio.storage.ProjectRepository
import java.time.Instant
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component

// Implement 레이어. 새 프로젝트 저장을 맡는다.
@Component
class ProjectAppender(
    private val projectRepository: ProjectRepository,
) {
    fun append(project: Project): Project {
        val now = Instant.now()
        val entity = ProjectEntity(
            projectId = project.id.value,
            productCode = project.productCode,
            ownerId = project.ownerId.value,
            title = project.storePage.title,
            shortDescription = project.storePage.shortDescription,
            thumbnailUrl = project.storePage.thumbnailUrl,
            videoUrl = project.storePage.videoUrl,
            content = project.storePage.content,
            price = project.storePage.price,
            genres = GenreCodes.join(project.storePage.genres),
            currentBuildId = project.currentBuildId?.value,
            contentVersion = project.contentVersion,
            createdAt = now,
            updatedAt = now,
        )
        try {
            // 유일 제약 위반을 여기서 알아채려고 바로 DB에 보낸다.
            projectRepository.saveAndFlush(entity)
            return project
        } catch (e: DataIntegrityViolationException) {
            // 중복 확인을 동시에 통과한 요청은 여기서 걸린다. 중복 확인이 던지는 것과 같은 예외로 바꾼다.
            val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
            if (violated.contains(ProjectEntity.UNIQUE_PRODUCT_CODE_CONSTRAINT)) {
                throw DuplicateProductCodeException()
            }
            throw e
        }
    }
}
