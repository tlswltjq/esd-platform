package com.esd.catalog.storage

import com.esd.catalog.domain.PageQuery
import com.esd.catalog.domain.Product
import com.esd.catalog.domain.ProductDetail
import com.esd.catalog.domain.ProductPage
import com.esd.catalog.domain.ReleaseSnapshot
import java.time.Instant
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Repository
import tools.jackson.databind.json.JsonMapper

// Data Access 레이어. 상품의 저장소다(store = 저장소). table product를 읽고 쓴다.
// domain 값을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
// 스냅샷은 JSON 문자열로 저장한다. 그 변환도 여기서 한다.
@Repository
class ProductRepository(
    private val productJpaRepository: ProductJpaRepository,
    private val jsonMapper: JsonMapper,
) {
    // 상품 하나. 스냅샷은 읽어 풀지 않는다. 없으면 null이다.
    fun find(productCode: String): Product? = productJpaRepository.findById(productCode).orElse(null)?.toProduct()

    // 상품 하나를 스냅샷과 함께 읽는다. 없으면 null이다.
    fun findDetail(productCode: String): ProductDetail? = productJpaRepository.findById(productCode).orElse(null)?.let {
        ProductDetail(it.toProduct(), jsonMapper.readValue(it.snapshot, ReleaseSnapshot::class.java))
    }

    // 최근 출시 순으로 한 페이지 읽는다. 출시 시각이 같으면 상품 코드 순이라 페이지 사이에 순서가 흔들리지 않는다.
    // 스냅샷 컬럼은 읽지 않는다(projection).
    fun findPage(query: PageQuery): ProductPage {
        val sort = Sort.by(Sort.Order.desc("releasedAt"), Sort.Order.asc("productCode"))
        val page = productJpaRepository.findSummariesBy(PageRequest.of(query.page, query.size, sort))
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

    // 상품 코드가 없으면 넣는다. 있으면 같은 프로젝트의 더 높은 버전일 때만 내용을 교체한다. 넣거나 바꿨으면 true다.
    // 한 문장이라 같은 상품의 출시가 동시에 와도 버전이 뒤로 가지 않는다.
    fun upsertIfNewer(snapshot: ReleaseSnapshot, releasedAt: Instant): Boolean = productJpaRepository.upsertIfNewer(
        productCode = snapshot.productCode,
        projectId = snapshot.projectId,
        ownerId = snapshot.ownerId,
        contentVersion = snapshot.contentVersion,
        title = snapshot.title,
        snapshot = jsonMapper.writeValueAsString(snapshot),
        releasedAt = releasedAt,
    ) == 1

    private fun ProductEntity.toProduct(): Product = Product(
        productCode = productCode,
        projectId = projectId,
        ownerId = ownerId,
        title = title,
        contentVersion = contentVersion,
        firstReleasedAt = firstReleasedAt,
        releasedAt = releasedAt,
    )
}
