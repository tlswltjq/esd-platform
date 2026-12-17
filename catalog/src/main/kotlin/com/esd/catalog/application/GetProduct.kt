package com.esd.catalog.application

import com.esd.catalog.domain.ProductDetail
import com.esd.catalog.domain.ProductReader
import org.springframework.stereotype.Service

// Business 레이어. 상품 하나를 스냅샷과 함께 조회한다.
@Service
class GetProduct(
    private val productReader: ProductReader,
) {
    fun execute(productCode: String): ProductDetail = productReader.getDetail(productCode)
}
