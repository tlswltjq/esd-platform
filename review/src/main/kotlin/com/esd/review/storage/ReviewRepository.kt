package com.esd.review.storage

import java.time.Instant
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ReviewRepository : JpaRepository<ReviewEntity, String> {
    // 목록용. ReviewSummaryRow에 적힌 컬럼만 읽어 스냅샷(큰 text)을 가져오지 않는다.
    fun findByStatus(status: String, pageable: Pageable): Page<ReviewSummaryRow>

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

// 목록에서 읽는 컬럼. 이름은 ReviewEntity의 필드와 같아야 한다.
interface ReviewSummaryRow {
    val reviewId: String
    val projectId: String
    val productCode: String
    val contentVersion: Long
    val title: String
    val status: String
    val requestedAt: Instant
    val receivedAt: Instant
}
