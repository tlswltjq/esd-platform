package com.esd.catalog.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

// 읽기에만 쓴다. 저장과 교체는 ProductJpaRepository.upsertIfNewer가 한다.
@Entity
@Table(name = "product")
class ProductEntity(
    @Id
    @Column(name = "product_code", nullable = false, length = 50)
    val productCode: String,

    @Column(name = "project_id", nullable = false, length = 36)
    val projectId: String,

    @Column(name = "owner_id", nullable = false, length = 36)
    val ownerId: String,

    @Column(name = "content_version", nullable = false)
    val contentVersion: Long,

    @Column(name = "title", nullable = false, length = 200)
    val title: String,

    // 출시한 내용(JSON).
    @Column(name = "snapshot", nullable = false, columnDefinition = "mediumtext")
    val snapshot: String,

    @Column(name = "first_released_at", nullable = false)
    val firstReleasedAt: Instant,

    @Column(name = "released_at", nullable = false)
    val releasedAt: Instant,
)
