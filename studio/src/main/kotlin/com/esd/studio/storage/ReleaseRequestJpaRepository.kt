package com.esd.studio.storage

import org.springframework.data.jpa.repository.JpaRepository

interface ReleaseRequestJpaRepository : JpaRepository<ReleaseRequestEntity, String> {
    // 그 버전에서 그 상태가 아닌 출시 요청. FAILED가 아닌 것은 많아야 하나다(uq_release_request_version_active).
    fun findByProjectIdAndContentVersionAndStatusNot(projectId: String, contentVersion: Long, status: String): ReleaseRequestEntity?

    fun findFirstByProjectIdOrderByCreatedAtDesc(projectId: String): ReleaseRequestEntity?

    fun findByReleaseRequestIdAndProjectId(releaseRequestId: String, projectId: String): ReleaseRequestEntity?
}
