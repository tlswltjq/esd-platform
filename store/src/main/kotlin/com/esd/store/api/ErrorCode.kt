package com.esd.store.api

import org.springframework.http.HttpStatus

// store가 돌려주는 오류 코드의 전체 목록. 코드는 "서비스-번호"이고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
// detail은 고정 문구다. 입력값이나 예외 메시지를 넣지 않는다.
enum class ErrorCode(
    val code: String,
    val status: HttpStatus,
    val detail: String,
) {
    PRODUCT_NOT_FOUND("STORE-001", HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다."),
    INVALID_PAGE("STORE-002", HttpStatus.BAD_REQUEST, "page는 0~10000, size는 1~100이어야 합니다."),
    INVALID_SEARCH(
        "STORE-003",
        HttpStatus.BAD_REQUEST,
        "q는 100자 이하, genres는 알려진 코드로 중복 없이, sort는 NEWEST, PRICE_ASC, PRICE_DESC 중 하나여야 합니다.",
    ),

    // Spring이 컨트롤러에 닿기 전에 거절한 요청(숫자가 아닌 page, 없는 경로, 지원하지 않는 메서드 등). 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("STORE-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 파라미터 형식을 확인해 주세요."),

    // 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("STORE-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
