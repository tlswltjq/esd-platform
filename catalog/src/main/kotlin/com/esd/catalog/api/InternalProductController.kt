package com.esd.catalog.api

import com.esd.catalog.application.GetProduct
import com.esd.catalog.application.ListProducts
import com.esd.catalog.domain.Product
import com.esd.catalog.domain.ProductDetail
import com.esd.catalog.domain.ProductPage
import com.esd.catalog.domain.ReleaseSnapshot
import java.time.Instant
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 서비스 간 내부 API(/internal/)다. 게이트웨이는 이 경로를 라우팅하지 않는다.
// 호출 권한은 SecurityConfiguration에 경로별로 모여 있다.
@RestController
class InternalProductController(
    private val listProducts: ListProducts,
    private val getProduct: GetProduct,
) {
    // 상품 목록. 최근 출시 순이다. 스냅샷은 싣지 않는다.
    @GetMapping("/internal/products")
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ProductListResponse = ProductListResponse.from(listProducts.execute(page, size))

    @GetMapping("/internal/products/{productCode}")
    fun get(@PathVariable productCode: String): ProductDetailResponse = ProductDetailResponse.from(getProduct.execute(productCode))
}

data class ProductListResponse(
    val items: List<ProductSummaryResponse>,
    val page: Int,
    val size: Int,
    // 상품의 전체 수.
    val total: Long,
) {
    companion object {
        fun from(page: ProductPage): ProductListResponse =
            ProductListResponse(page.items.map { ProductSummaryResponse.from(it) }, page.page, page.size, page.total)
    }
}

data class ProductSummaryResponse(
    val productCode: String,
    val projectId: String,
    val ownerId: String,
    val title: String,
    val contentVersion: Long,
    val firstReleasedAt: Instant,
    val releasedAt: Instant,
) {
    companion object {
        fun from(product: Product): ProductSummaryResponse = ProductSummaryResponse(
            productCode = product.productCode,
            projectId = product.projectId,
            ownerId = product.ownerId,
            title = product.title,
            contentVersion = product.contentVersion,
            firstReleasedAt = product.firstReleasedAt,
            releasedAt = product.releasedAt,
        )
    }
}

data class ProductDetailResponse(
    val productCode: String,
    val projectId: String,
    val ownerId: String,
    val title: String,
    val contentVersion: Long,
    val firstReleasedAt: Instant,
    val releasedAt: Instant,
    // 지금 출시된 내용.
    val snapshot: ReleaseSnapshot,
) {
    companion object {
        fun from(detail: ProductDetail): ProductDetailResponse = ProductDetailResponse(
            productCode = detail.product.productCode,
            projectId = detail.product.projectId,
            ownerId = detail.product.ownerId,
            title = detail.product.title,
            contentVersion = detail.product.contentVersion,
            firstReleasedAt = detail.product.firstReleasedAt,
            releasedAt = detail.product.releasedAt,
            snapshot = detail.snapshot,
        )
    }
}
