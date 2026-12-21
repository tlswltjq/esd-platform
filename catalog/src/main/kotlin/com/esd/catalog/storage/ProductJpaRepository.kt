package com.esd.catalog.storage

import java.time.Instant
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ProductJpaRepository : JpaRepository<ProductEntity, String> {
    // 목록용. ProductSummaryRow의 컬럼만 읽어 스냅샷(큰 text)을 가져오지 않는다.
    // 그 상품 코드 뒤의 상품을 상품 코드 순으로 limit개까지 읽는다. offset을 쓰지 않아 상품이 많아도 뒤쪽을 읽는 비용이 같다.
    fun findSummariesByProductCodeGreaterThanOrderByProductCode(productCode: String, limit: Limit): List<ProductSummaryRow>

    // 상품 코드가 없으면 넣는다. 있으면 같은 프로젝트의 더 높은 버전일 때만 내용을 교체한다.
    // 넣거나 바꾼 행의 수(1 또는 0)를 돌려준다. first_released_at은 처음 값을 유지한다.
    // 한 문장이라 같은 상품의 출시가 동시에 와도 버전이 뒤로 가지 않는다.
    @Modifying
    @Query(
        value = """
            insert into product (product_code, project_id, owner_id, content_version, title, snapshot, first_released_at, released_at)
            values (:productCode, :projectId, :ownerId, :contentVersion, :title, :snapshot, :releasedAt, :releasedAt)
            on conflict (product_code) do update
            set owner_id = excluded.owner_id, content_version = excluded.content_version, title = excluded.title,
                snapshot = excluded.snapshot, released_at = excluded.released_at
            where product.project_id = excluded.project_id and product.content_version < excluded.content_version
        """,
        nativeQuery = true,
    )
    fun upsertIfNewer(
        @Param("productCode") productCode: String,
        @Param("projectId") projectId: String,
        @Param("ownerId") ownerId: String,
        @Param("contentVersion") contentVersion: Long,
        @Param("title") title: String,
        @Param("snapshot") snapshot: String,
        @Param("releasedAt") releasedAt: Instant,
    ): Int
}

// 목록에서 읽는 컬럼. 이름은 ProductEntity의 필드와 같아야 한다.
interface ProductSummaryRow {
    val productCode: String
    val projectId: String
    val ownerId: String
    val contentVersion: Long
    val title: String
    val firstReleasedAt: Instant
    val releasedAt: Instant
}
