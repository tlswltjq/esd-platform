package com.esd.store.api

import com.esd.store.application.GetProduct
import com.esd.store.application.ListGenres
import com.esd.store.application.SearchProducts
import com.esd.store.domain.ProductCopy
import com.esd.store.domain.ProductCopyPage
import com.esd.store.domain.ProductSummary
import java.time.Instant
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 출시된 상품의 조회 API다. 인증 없이 응답한다. gateway가 로그인 없이 라우팅한다.
// 파라미터 값의 규칙은 여기서 보지 않는다. Business가 Implement의 검증 클래스로 확인한다.
@RestController
class ProductController(
    private val searchProducts: SearchProducts,
    private val getProduct: GetProduct,
    private val listGenres: ListGenres,
) {
    // genres는 "genres=RPG,ACTION"과 "genres=RPG&genres=ACTION" 둘 다 받는다. 고른 장르를 모두 가진 상품만 답한다.
    @GetMapping("/products")
    fun search(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) q: String?,
        @RequestParam(required = false) genres: List<String>?,
        @RequestParam(defaultValue = "NEWEST") sort: String,
    ): ProductListResponse = ProductListResponse.from(searchProducts.execute(page, size, q, genres, sort))

    @GetMapping("/products/{productCode}")
    fun get(@PathVariable productCode: String): ProductResponse = ProductResponse.from(getProduct.execute(productCode))

    @GetMapping("/genres")
    fun genres(): GenreListResponse = GenreListResponse(listGenres.execute().map { it.name })
}

data class ProductListResponse(
    val items: List<ProductSummaryResponse>,
    val page: Int,
    val size: Int,
    // 조건에 맞는 상품의 전체 수.
    val total: Long,
) {
    companion object {
        fun from(page: ProductCopyPage): ProductListResponse =
            ProductListResponse(page.items.map { ProductSummaryResponse.from(it) }, page.page, page.size, page.total)
    }
}

// 목록에는 본문과 영상 주소를 싣지 않는다.
data class ProductSummaryResponse(
    val productCode: String,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val price: Long,
    val currency: String,
    val genres: List<String>,
    // 최초 출시 시각. NEWEST 정렬의 기준이다.
    val firstReleasedAt: Instant,
) {
    companion object {
        fun from(product: ProductSummary): ProductSummaryResponse = ProductSummaryResponse(
            productCode = product.productCode,
            title = product.title,
            shortDescription = product.shortDescription,
            thumbnailUrl = product.thumbnailUrl,
            price = product.price,
            currency = product.currency,
            genres = product.genres,
            firstReleasedAt = product.firstReleasedAt,
        )
    }
}

// 소유자, 프로젝트 id, 빌드 파일 정보는 사본에 없어 응답에도 없다.
data class ProductResponse(
    val productCode: String,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val content: String,
    val price: Long,
    val currency: String,
    val genres: List<String>,
    val buildVersion: String,
    val firstReleasedAt: Instant,
    // 지금 내용의 출시 시각.
    val releasedAt: Instant,
) {
    companion object {
        fun from(product: ProductCopy): ProductResponse = ProductResponse(
            productCode = product.productCode,
            title = product.title,
            shortDescription = product.shortDescription,
            thumbnailUrl = product.thumbnailUrl,
            videoUrl = product.videoUrl,
            content = product.content,
            price = product.price,
            currency = product.currency,
            genres = product.genres,
            buildVersion = product.buildVersion,
            firstReleasedAt = product.firstReleasedAt,
            releasedAt = product.releasedAt,
        )
    }
}

data class GenreListResponse(
    val items: List<String>,
)
