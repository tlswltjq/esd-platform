package com.esd.store.domain

import com.esd.store.storage.CatalogCallFailedException
import com.esd.store.storage.CatalogClient
import org.springframework.stereotype.Component

// Implement 레이어. 정본인 catalog에서 상품을 읽는다. 실패는 CatalogUnavailableException이다.
@Component
class CatalogProductReader(
    private val catalogClient: CatalogClient,
) {
    fun readPage(page: Int, size: Int): CatalogProductPage {
        val body = try {
            catalogClient.listProducts(page, size)
        } catch (e: CatalogCallFailedException) {
            throw CatalogUnavailableException(e)
        }
        return CatalogProductPage(body.items.map { CatalogProductVersion(it.productCode, it.contentVersion) }, body.total)
    }

    // catalog에 그 상품이 없으면 null이다.
    fun find(productCode: String): CatalogProduct? {
        val body = try {
            catalogClient.getProduct(productCode)
        } catch (e: CatalogCallFailedException) {
            throw CatalogUnavailableException(e)
        } ?: return null
        return CatalogProduct(
            productCode = body.productCode,
            contentVersion = body.contentVersion,
            title = body.snapshot.title,
            shortDescription = body.snapshot.shortDescription,
            thumbnailUrl = body.snapshot.thumbnailUrl,
            videoUrl = body.snapshot.videoUrl,
            content = body.snapshot.content,
            price = body.snapshot.price,
            currency = body.snapshot.currency,
            genres = body.snapshot.genres,
            buildVersion = body.snapshot.buildVersion,
            firstReleasedAt = body.firstReleasedAt,
            releasedAt = body.releasedAt,
        )
    }
}
