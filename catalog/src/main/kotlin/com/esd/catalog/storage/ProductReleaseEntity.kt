package com.esd.catalog.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

// 읽기에만 쓴다. 저장은 ProductReleaseJpaRepository.insertIfAbsent가 한다.
@Entity
// table 이름이 release가 아닌 까닭: release는 MySQL의 예약어다.
@Table(name = "product_release")
class ProductReleaseEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val releaseId: String,

    @Column(name = "project_id", nullable = false, length = 36)
    val projectId: String,

    @Column(name = "product_code", nullable = false, length = 50)
    val productCode: String,

    @Column(name = "content_version", nullable = false)
    val contentVersion: Long,

    @Column(name = "released_at", nullable = false)
    val releasedAt: Instant,
)
