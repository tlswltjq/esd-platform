package com.esd.store.domain

// Implement 레이어의 port. 정본인 catalog에서 상품을 읽는다.
// 다른 서비스 호출이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 Data Access의 HttpCatalogProductReader다.
// 실패는 모두 CatalogUnavailableException이다.
interface CatalogProductReader {
    // 상품 코드 순의 한 페이지다. after는 앞 페이지의 next이고, 처음이면 null이다.
    fun readPage(after: String?, size: Int): CatalogProductPage

    // catalog에 그 상품이 없으면 null이다.
    fun find(productCode: String): CatalogProduct?
}
