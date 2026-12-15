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
@Table(name = "build")
class BuildEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val buildId: String,

    @Column(name = "project_id", nullable = false, length = 36)
    val projectId: String,

    @Column(name = "version", nullable = false, length = 100)
    val version: String,

    @Column(name = "file_name", nullable = false, length = 255)
    val fileName: String,

    @Column(name = "file_size", nullable = false)
    val fileSize: Long,

    @Column(name = "checksum", nullable = false, length = 64)
    val checksum: String,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,
) : Persistable<String> {
    // ProjectEntity와 같은 이유다.
    @Transient
    private var new: Boolean = true

    override fun getId(): String = buildId

    override fun isNew(): Boolean = new

    @PostPersist
    @PostLoad
    protected fun markNotNew() {
        new = false
    }
}
