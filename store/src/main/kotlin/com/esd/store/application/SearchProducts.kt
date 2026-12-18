package com.esd.store.application

import com.esd.store.domain.ProductCopyPage
import com.esd.store.domain.ProductCopyReader
import com.esd.store.domain.ProductSearchValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 출시된 상품을 제목과 장르로 검색해 한 페이지를 답한다.
@Service
class SearchProducts(
    private val productSearchValidator: ProductSearchValidator,
    private val productCopyReader: ProductCopyReader,
) {
    // 목록과 전체 수를 같은 시점의 값으로 읽으려고 묶는다.
    @Transactional(readOnly = true)
    fun execute(page: Int, size: Int, rawKeyword: String?, rawGenres: List<String>?, rawSort: String): ProductCopyPage {
        val search = productSearchValidator.validate(page, size, rawKeyword, rawGenres, rawSort)
        return productCopyReader.search(search)
    }
}
