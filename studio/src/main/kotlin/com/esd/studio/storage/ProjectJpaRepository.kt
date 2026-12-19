package com.esd.studio.storage

import jakarta.persistence.LockModeType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ProjectJpaRepository : JpaRepository<ProjectEntity, String> {
    fun existsByProductCode(productCode: String): Boolean

    fun findByOwnerId(ownerId: String, pageable: Pageable): Page<ProjectEntity>

    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 프로젝트를 고치는 다른 요청이 기다린다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ProjectEntity p where p.projectId = :projectId")
    fun findByIdForUpdate(@Param("projectId") projectId: String): ProjectEntity?
}
