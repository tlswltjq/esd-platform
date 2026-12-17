package com.esd.catalog.application

import com.esd.catalog.domain.PageValidator
import com.esd.catalog.domain.ProductPage
import com.esd.catalog.domain.ProductReader
import org.springframework.stereotype.Service

// Business 레이어. 상품 목록을 최근 출시 순으로 페이지 조회한다.
// 조회 한 번이라 트랜잭션을 열지 않는다.
@Service
class ListProducts(
    private val pageValidator: PageValidator,
    private val productReader: ProductReader,
) {
    fun execute(page: Int, size: Int): ProductPage {
        val query = pageValidator.validate(page, size)
        return productReader.findPage(query)
    }
}
