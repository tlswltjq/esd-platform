package com.esd.catalog.application

import com.esd.catalog.domain.PageValidator
import com.esd.catalog.domain.ProductPage
import com.esd.catalog.domain.ProductReader
import org.springframework.stereotype.Service

// Business 레이어. 상품 목록을 상품 코드 순으로 한 페이지씩 조회한다.
// 조회 한 번이라 트랜잭션을 열지 않는다.
@Service
class ListProducts(
    private val pageValidator: PageValidator,
    private val productReader: ProductReader,
) {
    fun execute(after: String?, size: Int): ProductPage {
        val query = pageValidator.validate(after, size)
        return productReader.findPage(query)
    }
}
