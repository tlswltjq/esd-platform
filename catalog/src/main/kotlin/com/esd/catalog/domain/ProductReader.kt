package com.esd.catalog.domain

import com.esd.catalog.storage.ProductRepository
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Implement 레이어. 상품 조회를 맡는다.
@Component
class ProductReader(
    private val productRepository: ProductRepository,
    private val jsonMapper: JsonMapper,
) {
    // 상품 하나를 스냅샷과 함께 읽는다. 없으면 ProductNotFoundException이다.
    fun getDetail(productCode: String): ProductDetail {
        val entity = productRepository.findById(productCode).orElseThrow { ProductNotFoundException() }
        val product = Product(
            productCode = entity.productCode,
            projectId = entity.projectId,
            ownerId = entity.ownerId,
            title = entity.title,
            contentVersion = entity.contentVersion,
            firstReleasedAt = entity.firstReleasedAt,
            releasedAt = entity.releasedAt,
        )
        return ProductDetail(product, jsonMapper.readValue(entity.snapshot, ReleaseSnapshot::class.java))
    }

    // 최근 출시 순으로 한 페이지 읽는다. 출시 시각이 같으면 상품 코드 순이라 페이지 사이에 순서가 흔들리지 않는다.
    // 스냅샷 컬럼은 읽지 않는다(projection).
    fun findPage(query: PageQuery): ProductPage {
        val sort = Sort.by(Sort.Order.desc("releasedAt"), Sort.Order.asc("productCode"))
        val page = productRepository.findSummariesBy(PageRequest.of(query.page, query.size, sort))
        return ProductPage(
            items = page.content.map {
                Product(
                    productCode = it.productCode,
                    projectId = it.projectId,
                    ownerId = it.ownerId,
                    title = it.title,
                    contentVersion = it.contentVersion,
                    firstReleasedAt = it.firstReleasedAt,
                    releasedAt = it.releasedAt,
                )
            },
            page = query.page,
            size = query.size,
            total = page.totalElements,
        )
    }
}
