package com.esd.review.storage

import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ReviewReceiptJpaRepository : JpaRepository<ReviewReceiptEntity, String> {
    // 같은 id가 이미 있으면 아무것도 하지 않는다. 넣은 행의 수(1 또는 0)를 돌려준다.
    // 같은 id를 넣는 다른 transaction이 있으면 그것이 끝날 때까지 기다렸다가 0을 받는다.
    @Modifying
    @Query(
        value = """
            insert into review_receipt (review_request_id, outcome, decided_at)
            values (:reviewRequestId, :outcome, :decidedAt)
            on duplicate key update review_request_id = review_request_id
        """,
        nativeQuery = true,
    )
    fun insertIfAbsent(
        @Param("reviewRequestId") reviewRequestId: String,
        @Param("outcome") outcome: String,
        @Param("decidedAt") decidedAt: Instant,
    ): Int
}
