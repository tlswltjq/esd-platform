package com.esd.review.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

// 읽기에만 쓴다. 저장은 ReviewJpaRepository.insertIfAbsent가, 판정은 decideIfRequested가 한다.
@Entity
@Table(name = "review")
class ReviewEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val reviewId: String,

    @Column(name = "project_id", nullable = false, length = 36)
    val projectId: String,

    @Column(name = "product_code", nullable = false, length = 50)
    val productCode: String,

    @Column(name = "owner_id", nullable = false, length = 36)
    val ownerId: String,

    @Column(name = "content_version", nullable = false)
    val contentVersion: Long,

    @Column(name = "title", nullable = false, length = 200)
    val title: String,

    // 요청 시점의 프로젝트 내용(JSON).
    @Column(name = "snapshot", nullable = false, columnDefinition = "mediumtext")
    val snapshot: String,

    @Column(name = "status", nullable = false, length = 20)
    val status: String,

    @Column(name = "requested_at", nullable = false)
    val requestedAt: Instant,

    @Column(name = "received_at", nullable = false)
    val receivedAt: Instant,
    // 아래 셋은 판정 전에는 비어 있다. 판정은 ReviewJpaRepository.decideIfRequested가 쓴다.
    @Column(name = "decided_by", length = 36)
    val decidedBy: String?,

    @Column(name = "decided_at")
    val decidedAt: Instant?,

    @Column(name = "rejection_reason", length = 2000)
    val rejectionReason: String?,
)
