package com.esd.studio.storage

import org.springframework.data.jpa.repository.JpaRepository

interface ReleaseRequestRepository : JpaRepository<ReleaseRequestEntity, String> {
    fun findByProjectIdAndContentVersion(projectId: String, contentVersion: Long): ReleaseRequestEntity?

    fun findFirstByProjectIdOrderByCreatedAtDesc(projectId: String): ReleaseRequestEntity?

    fun findByReleaseRequestIdAndProjectId(releaseRequestId: String, projectId: String): ReleaseRequestEntity?
}
