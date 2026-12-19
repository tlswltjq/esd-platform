package com.esd.payment.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

// 다른 서비스에 전달할 것 하나. 행은 OutboxRepository.insert가 만든다(seq는 DB가 매긴다).
@Entity
@Table(name = "outbox")
class OutboxEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val outboxId: String,

    @Column(name = "type", nullable = false, length = 50)
    val type: String,

    @Column(name = "key", nullable = false, length = 64)
    val key: String,

    @Column(name = "payload", nullable = false, columnDefinition = "text")
    val payload: String,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,

    @Column(name = "attempts", nullable = false)
    var attempts: Int,

    @Column(name = "next_attempt_at", nullable = false)
    var nextAttemptAt: Instant,

    @Column(name = "published_at")
    var publishedAt: Instant?,

    @Column(name = "failed_at")
    var failedAt: Instant?,

    @Column(name = "failed_status")
    var failedStatus: Int?,
)
