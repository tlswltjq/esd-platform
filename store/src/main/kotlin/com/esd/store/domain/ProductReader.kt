package com.esd.store.domain

import com.esd.store.storage.ProductRepository
import com.esd.store.storage.ProductSearchRepository
import org.springframework.stereotype.Component

// Implement 레이어. 사본 조회를 맡는다.
@Component
class ProductReader(
    private val productRepository: ProductRepository,
    private val productSearchRepository: ProductSearchRepository,
) {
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

    // 그 상품 코드의 사본. 없으면 null이다.
    fun find(productCode: String): Product? = productRepository.findById(productCode).orElse(null)?.let {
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

    // DB에는 장르 코드를 쉼표로 이어 적는다(ProductUpdater).
    private fun splitGenres(codes: String): List<String> = if (codes.isEmpty()) emptyList() else codes.split(",")

    // catalog의 버전 목록에서 사본이 없거나 사본보다 버전이 높은 상품의 코드만 고른다.
    fun findStale(versions: List<CatalogProductVersion>): List<String> {
        if (versions.isEmpty()) {
            return emptyList()
        }
        val copied: Map<String, Long> = productRepository.findVersions(versions.map { it.productCode })
            .associate { it.productCode to it.contentVersion }
        return versions.filter { (copied[it.productCode] ?: 0L) < it.contentVersion }.map { it.productCode }
    }
}
