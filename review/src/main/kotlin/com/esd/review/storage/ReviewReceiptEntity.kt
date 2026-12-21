package com.esd.review.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

// 읽기에만 쓴다. 저장은 ReviewReceiptJpaRepository.insertIfAbsent가 한다.
@Entity
@Table(name = "review_receipt")
class ReviewReceiptEntity(
    @Id
    @Column(name = "review_request_id", nullable = false, length = 36)
    val reviewRequestId: String,

    @Column(name = "outcome", nullable = false, length = 20)
    val outcome: String,

    @Column(name = "decided_at", nullable = false)
    val decidedAt: Instant,
)
