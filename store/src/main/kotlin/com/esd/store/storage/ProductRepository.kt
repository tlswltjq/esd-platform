package com.esd.store.storage

import com.esd.store.domain.CatalogProduct
import com.esd.store.domain.Product
import com.esd.store.domain.ProductPage
import com.esd.store.domain.ProductSearch
import com.esd.store.domain.ProductSort
import com.esd.store.domain.ProductSummary
import java.time.Instant
import org.springframework.stereotype.Repository

// Data Access 레이어. 상품 사본의 저장소다(store = 저장소). table product를 읽고 쓴다.
// domain 값을 받고 돌려준다. Entity와 repository는 이 패키지 밖에서 쓰지 않는다.
// 한 건 조회와 반영은 ProductJpaRepository(JPA), 검색은 ProductSearchRepository(SQL 조립)가 한다.
@Repository
class ProductRepository(
    private val productJpaRepository: ProductJpaRepository,
    private val productSearchRepository: ProductSearchRepository,
) {
    // 그 상품 코드의 사본. 없으면 null이다.
    fun find(productCode: String): Product? = productJpaRepository.findById(productCode).orElse(null)?.let {
        Product(
            productCode = it.productCode,
            contentVersion = it.contentVersion,
            title = it.title,
            shortDescription = it.shortDescription,
            thumbnailUrl = it.thumbnailUrl,
            videoUrl = it.videoUrl,
            content = it.content,
            price = it.price,
            currency = it.currency,
            genres = splitGenres(it.genres),
            buildVersion = it.buildVersion,
            firstReleasedAt = it.firstReleasedAt,
            releasedAt = it.releasedAt,
        )
    }

    // 그 상품 코드들의 사본 버전. 사본이 없는 코드는 결과에 없다.
    fun findVersions(productCodes: Collection<String>): Map<String, Long> =
        productJpaRepository.findVersions(productCodes).associate { it.productCode to it.contentVersion }

    // 조건에 맞는 상품의 한 페이지와 전체 수.
    fun search(search: ProductSearch): ProductPage {
        val genreCodes = search.genres.map { it.name }
        val orderBy = when (search.sort) {
            ProductSort.NEWEST -> ProductSearchRepository.OrderBy.FIRST_RELEASED_DESC
            ProductSort.PRICE_ASC -> ProductSearchRepository.OrderBy.PRICE_ASC
            ProductSort.PRICE_DESC -> ProductSearchRepository.OrderBy.PRICE_DESC
        }
        val total = productSearchRepository.count(search.keyword, genreCodes)
        val rows = productSearchRepository.find(search.keyword, genreCodes, orderBy, search.size, search.page.toLong() * search.size)
        return ProductPage(
            items = rows.map {
                ProductSummary(
                    productCode = it.productCode,
                    title = it.title,
                    shortDescription = it.shortDescription,
                    thumbnailUrl = it.thumbnailUrl,
                    price = it.price,
                    currency = it.currency,
                    genres = splitGenres(it.genres),
                    firstReleasedAt = it.firstReleasedAt,
                )
            },
            page = search.page,
            size = search.size,
            total = total,
        )
    }

    // 사본이 없으면 넣고, 더 높은 버전이면 교체한다. 넣거나 바꿨으면 true다. 같거나 낮은 버전이면 그대로 두고 false다.
    // 이 문장 하나가 트랜잭션이다.
    fun upsertIfNewer(product: CatalogProduct, syncedAt: Instant): Boolean = productJpaRepository.upsertIfNewer(
        productCode = product.productCode,
        contentVersion = product.contentVersion,
        title = product.title,
        shortDescription = product.shortDescription,
        thumbnailUrl = product.thumbnailUrl,
        videoUrl = product.videoUrl,
        content = product.content,
        price = product.price,
        currency = product.currency,
        genres = product.genres.joinToString(","),
        buildVersion = product.buildVersion,
        firstReleasedAt = product.firstReleasedAt,
        releasedAt = product.releasedAt,
        syncedAt = syncedAt,
    ) == 1

    // DB에는 장르 코드를 쉼표로 이어 적는다.
    private fun splitGenres(codes: String): List<String> = if (codes.isEmpty()) emptyList() else codes.split(",")
}
