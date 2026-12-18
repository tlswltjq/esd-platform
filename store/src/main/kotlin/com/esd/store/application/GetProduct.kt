package com.esd.store.application

import com.esd.store.domain.ProductCopy
import com.esd.store.domain.ProductCopyReader
import com.esd.store.domain.ProductNotFoundException
import org.springframework.stereotype.Service

// Business 레이어. 상품 코드로 출시된 상품 하나를 답한다. 조회 한 번이라 트랜잭션을 열지 않는다.
@Service
class GetProduct(
    private val productCopyReader: ProductCopyReader,
) {
    fun execute(productCode: String): ProductCopy = productCopyReader.find(productCode) ?: throw ProductNotFoundException()
}
