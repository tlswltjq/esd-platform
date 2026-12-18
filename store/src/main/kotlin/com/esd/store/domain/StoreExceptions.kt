package com.esd.store.domain

// 그런 상품이 없다.
class ProductNotFoundException : RuntimeException("PRODUCT_NOT_FOUND")

// page, size가 범위 밖이다.
class InvalidPageException : RuntimeException("INVALID_PAGE")

// q, genres, sort가 규칙에 맞지 않는다. 입력값은 담지 않는다.
class InvalidSearchException : RuntimeException("INVALID_SEARCH")

// catalog 조회에 실패했다. 연결 실패, 타임아웃, 거절, 읽지 못한 응답을 구분하지 않는다.
class CatalogUnavailableException(cause: Throwable?) : RuntimeException("CATALOG_UNAVAILABLE", cause)
