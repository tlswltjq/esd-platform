package com.esd.order.domain

// Implement 레이어의 port. 정본인 catalog에서 상품을 읽는다.
// 다른 서비스 호출이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 Data Access의 HttpCatalogProductReader다.
interface CatalogProductReader {
    // catalog에 그 상품이 없으면 null이다. 그 밖의 실패는 CatalogUnavailableException이다.
    fun find(productCode: String): CatalogProduct?
}
