package com.esd.studio.storage

import org.springframework.data.jpa.repository.JpaRepository

interface ReviewRequestRepository : JpaRepository<ReviewRequestEntity, String> {
    fun findFirstByProjectIdAndStatus(projectId: String, status: String): ReviewRequestEntity?

    fun findFirstByProjectIdOrderByCreatedAtDesc(projectId: String): ReviewRequestEntity?
}
