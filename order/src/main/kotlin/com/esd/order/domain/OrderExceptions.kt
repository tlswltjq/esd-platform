package com.esd.order.domain

// 주문 요청의 입력이 규칙에 맞지 않는다. 입력값은 담지 않는다.
class InvalidOrderRequestException : RuntimeException("INVALID_ORDER_REQUEST")

// catalog에 그 상품이 없다.
class ProductNotFoundException : RuntimeException("PRODUCT_NOT_FOUND")

// 구매자가 본 버전이나 가격이 catalog의 지금 값과 다르다. 다시 조회한 뒤 주문해야 한다.
class ProductChangedException : RuntimeException("PRODUCT_CHANGED")

// 가격이 0인 상품은 주문하지 않는다.
class FreeProductException : RuntimeException("FREE_PRODUCT")

// 같은 멱등 키로 다른 내용의 주문을 요청했다.
class RequestIdReusedException : RuntimeException("REQUEST_ID_REUSED")

// 같은 멱등 키의 주문이 이미 저장돼 있다. 동시에 온 같은 요청 중 늦은 쪽이 받는다.
class DuplicateOrderRequestException : RuntimeException("DUPLICATE_ORDER_REQUEST")

// page, size가 받을 수 있는 범위 밖이다. 입력값은 담지 않는다.
class InvalidPageException : RuntimeException("INVALID_PAGE")

// 그 구매자의 주문 중에 그 id가 없다. 없는 주문, 남의 주문, id 형식 오류를 구분하지 않는다.
class OrderNotFoundException : RuntimeException("ORDER_NOT_FOUND")

// payment가 보낸 결제 승인 요청이나 결제 결과의 입력이 규칙에 맞지 않는다. 입력값은 담지 않는다.
class InvalidPaymentRequestException : RuntimeException("INVALID_PAYMENT_REQUEST")

// 결제 가능 시간이 지난 주문이다.
class OrderExpiredException : RuntimeException("ORDER_EXPIRED")

// 주문의 상태가 그 요청을 받을 수 없다. 이미 끝난 주문, 다른 결제가 진행 중인 주문, 다른 결과가 적용된 주문.
class OrderNotPayableException : RuntimeException("ORDER_NOT_PAYABLE")

// catalog에서 상품을 읽지 못했다. 닿지 못함, 시간 초과, 거절, 읽을 수 없는 응답을 구분하지 않는다.
class CatalogUnavailableException(cause: Throwable?) : RuntimeException("CATALOG_UNAVAILABLE", cause)
