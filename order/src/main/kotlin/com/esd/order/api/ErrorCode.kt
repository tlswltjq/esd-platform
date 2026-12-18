package com.esd.order.api

import org.springframework.http.HttpStatus

// order가 돌려주는 오류 코드의 전체 목록. 코드는 "서비스-번호"이고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
// detail은 고정 문구다. 입력값이나 예외 메시지를 넣지 않는다.
enum class ErrorCode(
    val code: String,
    val status: HttpStatus,
    val detail: String,
) {
    // 게이트웨이가 서명한 내부 토큰이 없거나 확인에 실패했다. 이유(서명, 만료, 대상)는 구분하지 않는다.
    // 게이트웨이를 거친 요청에서는 나오지 않는다. order에 직접 닿은 요청이 받는다.
    UNAUTHENTICATED("ORDER-001", HttpStatus.UNAUTHORIZED, "인증 정보가 없거나 올바르지 않습니다."),
    // 누구인지는 확인됐지만 이 경로를 쓸 수 있는 쪽이 아니다(구매자가 아닌 계정, 다른 서비스).
    FORBIDDEN("ORDER-002", HttpStatus.FORBIDDEN, "이 경로를 쓸 권한이 없습니다."),

    INVALID_ORDER_REQUEST(
        "ORDER-003",
        HttpStatus.BAD_REQUEST,
        "requestId는 UUID, productCode는 상품 코드, contentVersion은 1 이상, amount는 0 이상이어야 합니다.",
    ),
    PRODUCT_NOT_FOUND("ORDER-004", HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다."),
    // 요청이 본 버전이나 가격이 지금 값과 다르다. 상품을 다시 조회한 뒤 주문해야 한다.
    PRODUCT_CHANGED("ORDER-005", HttpStatus.CONFLICT, "상품의 내용이나 가격이 바뀌었습니다. 다시 조회해 주세요."),
    FREE_PRODUCT("ORDER-006", HttpStatus.CONFLICT, "가격이 0인 상품은 주문할 수 없습니다."),
    REQUEST_ID_REUSED("ORDER-007", HttpStatus.CONFLICT, "같은 requestId로 다른 내용의 주문을 요청했습니다."),
    // catalog에서 상품을 읽지 못했다. 주문은 저장되지 않았다. 같은 요청을 다시 보내면 된다.
    CATALOG_UNAVAILABLE("ORDER-008", HttpStatus.BAD_GATEWAY, "주문을 처리하지 못했습니다. 잠시 뒤 다시 요청해 주세요."),

    INVALID_PAGE("ORDER-009", HttpStatus.BAD_REQUEST, "page는 0 이상 10000 이하, size는 1 이상 100 이하여야 합니다."),
    // 없는 주문, 남의 주문, id 형식 오류를 구분하지 않는다.
    ORDER_NOT_FOUND("ORDER-010", HttpStatus.NOT_FOUND, "주문을 찾을 수 없습니다."),

    // 아래 셋은 payment가 호출하는 내부 API의 오류다.
    ORDER_EXPIRED("ORDER-011", HttpStatus.CONFLICT, "결제 가능 시간이 지난 주문입니다."),
    // 이미 끝난 주문, 다른 결제가 진행 중인 주문, 다른 결과가 적용된 주문.
    ORDER_NOT_PAYABLE("ORDER-012", HttpStatus.CONFLICT, "주문의 상태가 이 요청을 받을 수 없습니다."),
    INVALID_PAYMENT_REQUEST(
        "ORDER-013",
        HttpStatus.BAD_REQUEST,
        "paymentId는 결제 id, buyerId는 계정 id, outcome은 PAID, FAILED, CANCELED 중 하나여야 합니다.",
    ),

    // Spring이 컨트롤러에 닿기 전에 거절한 요청(깨진 JSON, 없는 경로, 지원하지 않는 메서드 등). 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("ORDER-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 본문 형식을 확인해 주세요."),

    // 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("ORDER-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
