package com.esd.order.domain

import com.esd.order.storage.CatalogCallFailedException
import com.esd.order.storage.CatalogApi
import org.springframework.stereotype.Component

// Implement 레이어. 정본인 catalog에서 상품을 읽는다. 실패는 CatalogUnavailableException이다.
@Component
class CatalogProductReader(
    private val catalogApi: CatalogApi,
) {
    // catalog에 그 상품이 없으면 null이다.
    fun find(productCode: String): CatalogProduct? {
        val body = try {
            catalogApi.getProduct(productCode)
        } catch (e: CatalogCallFailedException) {
            throw CatalogUnavailableException(e)
        } ?: return null
        return CatalogProduct(
            productCode = body.productCode,
            contentVersion = body.contentVersion,
            title = body.snapshot.title,
            price = body.snapshot.price,
            currency = body.snapshot.currency,
        )
    }
}
