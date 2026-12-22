package com.esd.catalog.storage

import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ProductReleaseJpaRepository : JpaRepository<ProductReleaseEntity, String> {
    // 같은 id가 이미 있으면 아무것도 하지 않는다. 넣은 행의 수(1 또는 0)를 돌려준다.
    @Modifying
    @Query(
        value = """
            insert into product_release (id, project_id, product_code, content_version, released_at)
            values (:id, :projectId, :productCode, :contentVersion, :releasedAt)
            on duplicate key update id = id
        """,
        nativeQuery = true,
    )
    fun insertIfAbsent(
        @Param("id") id: String,
        @Param("projectId") projectId: String,
        @Param("productCode") productCode: String,
        @Param("contentVersion") contentVersion: Long,
        @Param("releasedAt") releasedAt: Instant,
    ): Int

    // 지운 행의 수를 돌려준다. 한 문장으로 바로 지운다.
    @Modifying
    @Query("delete from ProductReleaseEntity r where r.releaseId = :id")
    fun deleteByReleaseId(@Param("id") id: String): Int
}
