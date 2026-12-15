package com.esd.studio.domain

import com.esd.studio.storage.ProjectEntity
import com.esd.studio.storage.ProjectRepository
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Component

// Implement 레이어. 프로젝트 조회를 맡는다.
@Component
class ProjectReader(
    private val projectRepository: ProjectRepository,
) {
    fun existsByProductCode(productCode: String): Boolean = projectRepository.existsByProductCode(productCode)

    // 내 프로젝트를 읽는다. 없으면(id의 모양이 틀린 경우 포함) ProjectNotFoundException, 남의 것이면 NotProjectOwnerException이다.
    fun getOwned(rawProjectId: String, ownerId: AccountId): Project {
        val projectId = ProjectId.parse(rawProjectId) ?: throw ProjectNotFoundException()
        val entity = projectRepository.findById(projectId.value).orElse(null) ?: throw ProjectNotFoundException()
        return owned(entity, ownerId)
    }

    // getOwned와 같되 행을 잠근다. 트랜잭션 안에서 불러야 하고, 그 트랜잭션이 끝날 때까지
    // 같은 프로젝트를 고치는 다른 요청이 기다린다. "읽고, 확인하고, 고친다"가 끼어들기 없이 이어진다.
    fun getOwnedForUpdate(rawProjectId: String, ownerId: AccountId): Project {
        val projectId = ProjectId.parse(rawProjectId) ?: throw ProjectNotFoundException()
        val entity = projectRepository.findByIdForUpdate(projectId.value) ?: throw ProjectNotFoundException()
        return owned(entity, ownerId)
    }

    // 내 프로젝트를 최근에 만든 순으로 읽는다.
    fun findPageByOwner(ownerId: AccountId, query: PageQuery): ProjectPage {
        val sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("projectId"))
        val page = projectRepository.findByOwnerId(ownerId.value, PageRequest.of(query.page, query.size, sort))
        return ProjectPage(
            items = page.content.map { it.toProject() },
            page = query.page,
            size = query.size,
            total = page.totalElements,
        )
    }

    private fun owned(entity: ProjectEntity, ownerId: AccountId): Project {
        val project = entity.toProject()
        if (!project.isOwnedBy(ownerId)) {
            throw NotProjectOwnerException()
        }
        return project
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
