package com.esd.studio.storage

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock

interface ReleaseRequestJpaRepository : JpaRepository<ReleaseRequestEntity, String> {
    // 그 버전에서 그 상태가 아닌 출시 요청. FAILED가 아닌 것은 많아야 하나다(uq_release_request_version_active).
    fun findByProjectIdAndContentVersionAndStatusNot(projectId: String, contentVersion: Long, status: String): ReleaseRequestEntity?

    fun findFirstByProjectIdOrderByCreatedAtDesc(projectId: String): ReleaseRequestEntity?

    fun findByReleaseRequestIdAndProjectId(releaseRequestId: String, projectId: String): ReleaseRequestEntity?

    // 그 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 다른 트랜잭션이 이 행을 바꾸지 못한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findWithLockByReleaseRequestId(releaseRequestId: String): ReleaseRequestEntity?
}
