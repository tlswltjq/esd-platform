package com.esd.studio.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import jakarta.persistence.Table
import jakarta.persistence.Transient
import java.time.Instant
import org.springframework.data.domain.Persistable

@Entity
@Table(name = "review_request")
class ReviewRequestEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val reviewRequestId: String,

    @Column(name = "project_id", nullable = false, length = 36)
    val projectId: String,

    @Column(name = "content_version", nullable = false)
    val contentVersion: Long,

    @Column(name = "build_id", nullable = false, length = 36)
    val buildId: String,

    // 요청 시점의 프로젝트 내용(JSON).
    @Column(name = "snapshot", nullable = false, columnDefinition = "mediumtext")
    val snapshot: String,

    @Column(name = "status", nullable = false, length = 20)
    val status: String,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,

    // 아래 둘은 review가 결과를 알린 뒤에 있다. ReviewRequestJpaRepository.applyResultIfRequested가 쓴다.
    @Column(name = "decided_at")
    val decidedAt: Instant? = null,

    @Column(name = "rejection_reason", length = 2000)
    val rejectionReason: String? = null,
) : Persistable<String> {
    // ProjectEntity와 같은 이유다.
    @Transient
    private var new: Boolean = true

    override fun getId(): String = reviewRequestId

    override fun isNew(): Boolean = new

    @PostPersist
    @PostLoad
    protected fun markNotNew() {
        new = false
    }
}
