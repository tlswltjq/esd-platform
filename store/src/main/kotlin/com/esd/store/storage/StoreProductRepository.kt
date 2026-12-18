package com.esd.store.storage

import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.transaction.annotation.Transactional

interface StoreProductRepository : JpaRepository<StoreProductEntity, String> {
    // 그 상품 코드들의 사본 버전. 사본이 없는 코드는 결과에 없다.
    @Query("select p.productCode as productCode, p.contentVersion as contentVersion from StoreProductEntity p where p.productCode in :productCodes")
    fun findVersions(@Param("productCodes") productCodes: Collection<String>): List<StoreProductVersionRow>

    // 사본이 없으면 넣고, 있으면 더 높은 버전일 때만 교체한다. 넣거나 바꾼 행의 수(1 또는 0)를 돌려준다.
    // 한 문장이라 같은 상품이 동시에 들어와도 버전이 뒤로 가지 않는다.
    // 동기화는 HTTP 호출 사이에 트랜잭션을 열지 않으므로, 이 문장 하나가 트랜잭션이다.
    @Transactional
    @Modifying
    @Query(
        value = """
            insert into store_product (product_code, content_version, title, short_description, thumbnail_url, video_url,
                content, price, currency, genres, build_version, first_released_at, released_at, synced_at)
            values (:productCode, :contentVersion, :title, :shortDescription, :thumbnailUrl, :videoUrl,
                :content, :price, :currency, :genres, :buildVersion, :firstReleasedAt, :releasedAt, :syncedAt)
            on conflict (product_code) do update
            set content_version = excluded.content_version, title = excluded.title,
                short_description = excluded.short_description, thumbnail_url = excluded.thumbnail_url,
                video_url = excluded.video_url, content = excluded.content, price = excluded.price,
                currency = excluded.currency, genres = excluded.genres, build_version = excluded.build_version,
                first_released_at = excluded.first_released_at, released_at = excluded.released_at,
                synced_at = excluded.synced_at
            where store_product.content_version < excluded.content_version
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

interface StoreProductVersionRow {
    val productCode: String
    val contentVersion: Long
}
