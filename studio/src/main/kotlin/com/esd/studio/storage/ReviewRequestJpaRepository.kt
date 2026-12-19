package com.esd.studio.storage

import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ReviewRequestJpaRepository : JpaRepository<ReviewRequestEntity, String> {
    fun findFirstByProjectIdAndStatus(projectId: String, status: String): ReviewRequestEntity?

    fun findFirstByProjectIdOrderByCreatedAtDesc(projectId: String): ReviewRequestEntity?

    fun findFirstByProjectIdAndContentVersionAndStatusOrderByCreatedAtDesc(
        projectId: String,
        contentVersion: Long,
        status: String,
    ): ReviewRequestEntity?

    // 결과를 기다리는(REQUESTED) 요청만 FAILED로 끝낸다. 바꾼 행의 수(1 또는 0)를 돌려준다.
    @Modifying
    @Query(value = "update review_request set status = 'FAILED' where id = :id and status = 'REQUESTED'", nativeQuery = true)
    fun failIfRequested(@Param("id") id: String): Int

    // 결과를 기다리는(REQUESTED) 요청에만 결과를 적는다. 바꾼 행의 수(1 또는 0)를 돌려준다.
    // "기다리는 중인지 보고 적는다"를 DB의 한 문장으로 해서, 같은 결과가 동시에 와도 한 번만 적힌다.
    @Modifying
    @Query(
        value = """
            update review_request
            set status = :status, decided_at = :decidedAt, rejection_reason = :rejectionReason
            where id = :id and status = 'REQUESTED'
        """,
        nativeQuery = true,
    )
    fun applyResultIfRequested(
        @Param("id") id: String,
        @Param("status") status: String,
        @Param("decidedAt") decidedAt: Instant,
        @Param("rejectionReason") rejectionReason: String?,
    ): Int
}
