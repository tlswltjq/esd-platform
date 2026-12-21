package com.esd.store.storage

import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.transaction.annotation.Transactional

interface ProductJpaRepository : JpaRepository<ProductEntity, String> {
    // 그 상품 코드들의 사본 버전. 사본이 없는 코드는 결과에 없다.
    @Query("select p.productCode as productCode, p.contentVersion as contentVersion from ProductEntity p where p.productCode in :productCodes")
    fun findVersions(@Param("productCodes") productCodes: Collection<String>): List<ProductVersionRow>

    // 사본이 없으면 넣고, 있으면 더 높은 버전일 때만 교체한다. 넣었으면 1, 바꿨으면 2, 그대로 뒀으면 0을 돌려준다(MySQL의 규칙).
    // 한 문장이라 같은 상품이 동시에 들어와도 버전이 뒤로 가지 않는다.
    // MySQL의 on duplicate key update에는 where가 없다. column마다 "새 버전이 더 높으면 새 값, 아니면 지금 값"으로 적는다.
    // 대입은 적은 순서대로 실행되고 뒤의 식은 앞에서 바뀐 값을 본다. 그래서 비교에 쓰는 content_version을 맨 끝에 바꾼다.
    // 동기화는 HTTP 호출 사이에 트랜잭션을 열지 않으므로, 이 문장 하나가 트랜잭션이다.
    @Transactional
    @Modifying
    @Query(
        value = """
            insert into product (product_code, content_version, title, short_description, thumbnail_url, video_url,
                content, price, currency, genres, build_version, first_released_at, released_at, synced_at)
            values (:productCode, :contentVersion, :title, :shortDescription, :thumbnailUrl, :videoUrl,
                :content, :price, :currency, :genres, :buildVersion, :firstReleasedAt, :releasedAt, :syncedAt)
            as new
            on duplicate key update
                title = if(new.content_version > product.content_version, new.title, product.title),
                short_description = if(new.content_version > product.content_version, new.short_description, product.short_description),
                thumbnail_url = if(new.content_version > product.content_version, new.thumbnail_url, product.thumbnail_url),
                video_url = if(new.content_version > product.content_version, new.video_url, product.video_url),
                content = if(new.content_version > product.content_version, new.content, product.content),
                price = if(new.content_version > product.content_version, new.price, product.price),
                currency = if(new.content_version > product.content_version, new.currency, product.currency),
                genres = if(new.content_version > product.content_version, new.genres, product.genres),
                build_version = if(new.content_version > product.content_version, new.build_version, product.build_version),
                first_released_at = if(new.content_version > product.content_version, new.first_released_at, product.first_released_at),
                released_at = if(new.content_version > product.content_version, new.released_at, product.released_at),
                synced_at = if(new.content_version > product.content_version, new.synced_at, product.synced_at),
                content_version = greatest(product.content_version, new.content_version)
        """,
        nativeQuery = true,
    )
    fun upsertIfNewer(
        @Param("productCode") productCode: String,
        @Param("contentVersion") contentVersion: Long,
        @Param("title") title: String,
        @Param("shortDescription") shortDescription: String,
        @Param("thumbnailUrl") thumbnailUrl: String?,
        @Param("videoUrl") videoUrl: String?,
        @Param("content") content: String,
        @Param("price") price: Long,
        @Param("currency") currency: String,
        @Param("genres") genres: String,
        @Param("buildVersion") buildVersion: String,
        @Param("firstReleasedAt") firstReleasedAt: Instant,
        @Param("releasedAt") releasedAt: Instant,
        @Param("syncedAt") syncedAt: Instant,
    ): Int
}

interface ProductVersionRow {
    val productCode: String
    val contentVersion: Long
}
