package com.esd.order.domain

import org.springframework.stereotype.Component

// Implement 레이어. 주문할 수 있는 상품을 정본인 catalog에서 찾는다.
@Component
class OrderableProductFinder(
    private val catalogProductReader: CatalogProductReader,
) {
    // 구매자가 본 버전과 가격 그대로인 유료 상품만 돌려준다.
    //   catalog에 없다               -> ProductNotFoundException
    //   버전이나 가격이 달라졌다       -> ProductChangedException
    //   무료 상품이다                 -> FreeProductException
    fun find(request: OrderRequest): CatalogProduct {
        val product = catalogProductReader.find(request.productCode) ?: throw ProductNotFoundException()
        if (product.contentVersion != request.contentVersion || product.price != request.amount) {
            throw ProductChangedException()
        }
        if (product.price == 0L) {
            throw FreeProductException()
        }
        return product
    }
}
