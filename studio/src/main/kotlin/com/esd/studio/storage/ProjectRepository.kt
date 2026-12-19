package com.esd.studio.storage

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.BuildId
import com.esd.studio.domain.DuplicateProductCodeException
import com.esd.studio.domain.GenreCodes
import com.esd.studio.domain.PageQuery
import com.esd.studio.domain.Project
import com.esd.studio.domain.ProjectId
import com.esd.studio.domain.ProjectPage
import com.esd.studio.domain.StorePage
import java.time.Instant
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Repository

// Data Access 레이어. 프로젝트의 저장소다(store = 저장소). table project를 읽고 쓴다.
// domain 값(Project)을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
@Repository
class ProjectRepository(
    private val projectJpaRepository: ProjectJpaRepository,
) {
    // 새 프로젝트를 저장한다. 상품 코드가 겹치면 DuplicateProductCodeException이다.
    fun append(project: Project, now: Instant) {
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
            projectJpaRepository.saveAndFlush(entity)
        } catch (e: DataIntegrityViolationException) {
            // 중복 확인을 동시에 통과한 요청은 여기서 걸린다. 중복 확인이 던지는 것과 같은 예외로 바꾼다.
            val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
            if (violated.contains(ProjectEntity.UNIQUE_PRODUCT_CODE_CONSTRAINT)) {
                throw DuplicateProductCodeException()
            }
            throw e
        }
    }

    fun existsByProductCode(productCode: String): Boolean = projectJpaRepository.existsByProductCode(productCode)

    fun find(projectId: ProjectId): Project? = projectJpaRepository.findById(projectId.value).orElse(null)?.toProject()

    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 프로젝트를 고치는 다른 요청이 기다린다.
    fun lock(projectId: ProjectId): Project? = projectJpaRepository.findByIdForUpdate(projectId.value)?.toProject()

    // 그 계정의 프로젝트를 최근에 만든 순으로 한 쪽 읽는다.
    fun findPageByOwner(ownerId: AccountId, query: PageQuery): ProjectPage {
        val sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("projectId"))
        val page = projectJpaRepository.findByOwnerId(ownerId.value, PageRequest.of(query.page, query.size, sort))
        return ProjectPage(
            items = page.content.map { it.toProject() },
            page = query.page,
            size = query.size,
            total = page.totalElements,
        )
    }

    // 바뀔 수 있는 값(스토어 페이지, 현재 빌드, 버전)을 저장한다. 없는 프로젝트면 false다.
    fun update(project: Project, now: Instant): Boolean {
        val entity = projectJpaRepository.findById(project.id.value).orElse(null) ?: return false
        entity.title = project.storePage.title
        entity.shortDescription = project.storePage.shortDescription
        entity.thumbnailUrl = project.storePage.thumbnailUrl
        entity.videoUrl = project.storePage.videoUrl
        entity.content = project.storePage.content
        entity.price = project.storePage.price
        entity.genres = GenreCodes.join(project.storePage.genres)
        entity.currentBuildId = project.currentBuildId?.value
        entity.contentVersion = project.contentVersion
        entity.updatedAt = now
        projectJpaRepository.save(entity)
        return true
    }

    private fun ProjectEntity.toProject(): Project = Project(
        id = ProjectId(projectId),
        productCode = productCode,
        ownerId = AccountId(ownerId),
        storePage = StorePage(
            title = title,
            shortDescription = shortDescription,
            thumbnailUrl = thumbnailUrl,
            videoUrl = videoUrl,
            content = content,
            price = price,
            genres = GenreCodes.split(genres),
        ),
        currentBuildId = currentBuildId?.let { BuildId(it) },
        contentVersion = contentVersion,
    )
}
