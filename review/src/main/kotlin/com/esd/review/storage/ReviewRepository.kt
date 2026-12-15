package com.esd.review.storage

import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ReviewRepository : JpaRepository<ReviewEntity, String> {
    // 같은 id가 이미 있으면 아무것도 하지 않는다. 넣은 행의 수(1 또는 0)를 돌려준다.
    @Modifying
    @Query(
        value = """
            insert into review (id, project_id, product_code, owner_id, content_version, title, snapshot, status, requested_at, received_at)
            values (:id, :projectId, :productCode, :ownerId, :contentVersion, :title, :snapshot, :status, :requestedAt, :receivedAt)
            on conflict (id) do nothing
        """,
        nativeQuery = true,
    )
    fun insertIfAbsent(
        @Param("id") id: String,
        @Param("projectId") projectId: String,
        @Param("productCode") productCode: String,
        @Param("ownerId") ownerId: String,
        @Param("contentVersion") contentVersion: Long,
        @Param("title") title: String,
        @Param("snapshot") snapshot: String,
        @Param("status") status: String,
        @Param("requestedAt") requestedAt: Instant,
        @Param("receivedAt") receivedAt: Instant,
    ): Int
}
