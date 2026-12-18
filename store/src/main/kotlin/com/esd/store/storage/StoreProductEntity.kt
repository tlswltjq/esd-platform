package com.esd.store.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

// 읽기에만 쓴다. 저장과 교체는 StoreProductRepository.upsertIfNewer가 한다.
@Entity
@Table(name = "store_product")
class StoreProductEntity(
    @Id
    @Column(name = "product_code", nullable = false, length = 50)
    val productCode: String,

    @Column(name = "content_version", nullable = false)
    val contentVersion: Long,

    @Column(name = "title", nullable = false, length = 200)
    val title: String,

    @Column(name = "short_description", nullable = false, length = 500)
    val shortDescription: String,

    @Column(name = "thumbnail_url", length = 1000)
    val thumbnailUrl: String?,

    @Column(name = "video_url", length = 1000)
    val videoUrl: String?,

    @Column(name = "content", nullable = false, columnDefinition = "text")
    val content: String,

    @Column(name = "price", nullable = false)
    val price: Long,

    @Column(name = "currency", nullable = false, length = 3)
    val currency: String,

    // 장르 코드를 쉼표로 이은 값.
    @Column(name = "genres", nullable = false, length = 100)
    val genres: String,

    @Column(name = "build_version", nullable = false, length = 100)
    val buildVersion: String,

    @Column(name = "first_released_at", nullable = false)
    val firstReleasedAt: Instant,

    @Column(name = "released_at", nullable = false)
    val releasedAt: Instant,

    @Column(name = "synced_at", nullable = false)
    val syncedAt: Instant,
)
