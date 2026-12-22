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
@Table(name = "project")
class ProjectEntity(
    // 앱이 만든 값을 그대로 쓴다. DB가 번호를 매기지 않는다.
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val projectId: String,

    @Column(name = "product_code", nullable = false, length = 50)
    val productCode: String,

    @Column(name = "owner_id", nullable = false, length = 36)
    val ownerId: String,

    @Column(name = "title", nullable = false, length = 200)
    var title: String,

    @Column(name = "short_description", nullable = false, length = 500)
    var shortDescription: String,

    @Column(name = "thumbnail_url", length = 1000)
    var thumbnailUrl: String?,

    @Column(name = "video_url", length = 1000)
    var videoUrl: String?,

    @Column(name = "content", nullable = false, columnDefinition = "mediumtext")
    var content: String,

    @Column(name = "price", nullable = false)
    var price: Long,

    // 장르 코드를 쉼표로 이은 값. 없으면 빈 문자열이다.
    @Column(name = "genres", nullable = false, length = 100)
    var genres: String,

    @Column(name = "current_build_id", length = 36)
    var currentBuildId: String?,

    @Column(name = "content_version", nullable = false)
    var contentVersion: Long,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant,
) : Persistable<String> {
    // id를 앱이 정하면 Spring Data는 id만 보고 새 행인지 알 수 없다.
    // 직접 알려 주지 않으면 저장할 때마다 SELECT를 먼저 한다.
    @Transient
    private var new: Boolean = true

    override fun getId(): String = projectId

    override fun isNew(): Boolean = new

    @PostPersist
    @PostLoad
    protected fun markNotNew() {
        new = false
    }

    companion object {
        // V1__create_project.sql의 유일 제약 이름. 제약 위반이 상품 코드 중복인지 알아보는 데 쓴다.
        const val UNIQUE_PRODUCT_CODE_CONSTRAINT = "uq_project_product_code"
    }
}
