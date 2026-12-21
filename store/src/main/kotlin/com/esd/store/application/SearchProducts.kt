package com.esd.store.application

import com.esd.store.domain.ProductPage
import com.esd.store.domain.ProductReader
import com.esd.store.domain.ProductSearchValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 출시된 상품을 제목과 장르로 검색해 한 페이지를 답한다.
@Service
class SearchProducts(
    private val productSearchValidator: ProductSearchValidator,
    private val productReader: ProductReader,
) {
    // 읽기 여러 번을 read-only 트랜잭션 하나(DB 연결 하나)로 묶는다. 같은 시점을 보장하지는 않는다.
    // 격리 수준이 READ COMMITTED라 문장마다 그때 커밋된 값을 읽는다. 그 사이 값이 바뀌면 한 응답에 다른 시점의 값이 섞일 수 있고, 다시 조회하면 맞는다.
    @Transactional(readOnly = true)
    fun execute(page: Int, size: Int, rawKeyword: String?, rawGenres: List<String>?, rawSort: String): ProductPage {
        val search = productSearchValidator.validate(page, size, rawKeyword, rawGenres, rawSort)
        return productReader.search(search)
    }
}
