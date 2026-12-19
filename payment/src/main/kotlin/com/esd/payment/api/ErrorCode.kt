package com.esd.payment.api

import org.springframework.http.HttpStatus

// payment가 돌려주는 오류 코드의 전체 목록. 코드는 "서비스-번호"이고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
// detail은 고정 문구다. 입력값이나 예외 메시지를 넣지 않는다.
enum class ErrorCode(
    val code: String,
    val status: HttpStatus,
    val detail: String,
) {
    // 게이트웨이가 서명한 내부 토큰이 없거나 확인에 실패했다. 이유(서명, 만료, 대상)는 구분하지 않는다.
    // 게이트웨이를 거친 요청에서는 나오지 않는다. payment에 직접 닿은 요청이 받는다.
    UNAUTHENTICATED("PAYMENT-001", HttpStatus.UNAUTHORIZED, "인증 정보가 없거나 올바르지 않습니다."),
    // 누구인지는 확인됐지만 이 경로를 쓸 수 있는 쪽이 아니다(구매자가 아닌 계정, 다른 서비스).
    FORBIDDEN("PAYMENT-002", HttpStatus.FORBIDDEN, "이 경로를 쓸 권한이 없습니다."),

    INVALID_CHARGE_REQUEST(
        "PAYMENT-003",
        HttpStatus.BAD_REQUEST,
        "requestId는 UUID, amount는 1000 이상 1000000 이하여야 합니다.",
    ),
    REQUEST_ID_REUSED("PAYMENT-004", HttpStatus.CONFLICT, "같은 requestId로 다른 내용을 요청했습니다."),
    BALANCE_LIMIT_EXCEEDED("PAYMENT-005", HttpStatus.CONFLICT, "잔액은 10000000을 넘을 수 없습니다."),

    INVALID_PAYMENT_REQUEST("PAYMENT-006", HttpStatus.BAD_REQUEST, "orderId는 주문 id여야 합니다."),
    // 없는 주문, 남의 주문을 구분하지 않는다.
    ORDER_NOT_FOUND("PAYMENT-007", HttpStatus.NOT_FOUND, "주문을 찾을 수 없습니다."),
    ORDER_EXPIRED("PAYMENT-008", HttpStatus.CONFLICT, "결제 가능 시간이 지난 주문입니다."),
    // 이미 끝난 주문 등.
    ORDER_NOT_PAYABLE("PAYMENT-009", HttpStatus.CONFLICT, "결제할 수 없는 상태의 주문입니다."),
    // 차감하지 않았다. 주문은 다시 결제할 수 있다.
    INSUFFICIENT_BALANCE("PAYMENT-010", HttpStatus.CONFLICT, "잔액이 부족합니다."),
    // 없는 결제, 남의 결제, id 형식 오류를 구분하지 않는다.
    PAYMENT_NOT_FOUND("PAYMENT-011", HttpStatus.NOT_FOUND, "결제를 찾을 수 없습니다."),
    // order를 호출하지 못했다. 같은 요청을 다시 보내면 이어서 처리한다. 두 번 차감되지 않는다.
    ORDER_UNAVAILABLE("PAYMENT-012", HttpStatus.BAD_GATEWAY, "결제를 끝내지 못했습니다. 잠시 뒤 같은 요청을 다시 보내 주세요."),

    // Spring이 컨트롤러에 닿기 전에 거절한 요청(깨진 JSON, 없는 경로, 지원하지 않는 메서드 등). 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("PAYMENT-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 본문 형식을 확인해 주세요."),

    // 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("PAYMENT-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
