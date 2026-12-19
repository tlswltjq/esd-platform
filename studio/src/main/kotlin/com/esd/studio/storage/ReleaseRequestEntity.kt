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
@Table(name = "release_request")
class ReleaseRequestEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val releaseRequestId: String,

    @Column(name = "project_id", nullable = false, length = 36)
    val projectId: String,

    @Column(name = "review_request_id", nullable = false, length = 36)
    val reviewRequestId: String,

    @Column(name = "content_version", nullable = false)
    val contentVersion: Long,

    @Column(name = "status", nullable = false, length = 20)
    var status: String,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,

    // catalog가 출시를 저장한 시각. COMPLETED가 되기 전에는 없다.
    @Column(name = "released_at")
    var releasedAt: Instant?,
) : Persistable<String> {
    // ProjectEntity와 같은 이유다.
    @Transient
    private var new: Boolean = true

    override fun getId(): String = releaseRequestId

    override fun isNew(): Boolean = new

    @PostPersist
    @PostLoad
    protected fun markNotNew() {
        new = false
    }
}
