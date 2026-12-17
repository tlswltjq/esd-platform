package com.esd.catalog.api

import org.springframework.http.HttpStatus

// catalog가 돌려주는 오류 코드의 전체 목록. 코드는 "서비스-번호"이고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
// detail은 고정 문구다. 입력값이나 예외 메시지를 넣지 않는다.
enum class ErrorCode(
    val code: String,
    val status: HttpStatus,
    val detail: String,
) {
    // 내부 토큰이 없거나 확인에 실패했다. 이유(서명, 만료, 대상, 발급자)는 구분하지 않는다.
    UNAUTHENTICATED("CATALOG-001", HttpStatus.UNAUTHORIZED, "인증 정보가 없거나 올바르지 않습니다."),

    // 호출 서비스는 확인됐지만 이 경로의 권한이 없다.
    FORBIDDEN("CATALOG-002", HttpStatus.FORBIDDEN, "이 경로를 쓸 권한이 없습니다."),
    INVALID_RELEASE("CATALOG-003", HttpStatus.BAD_REQUEST, "출시 요청의 id 모양이나 값이 올바르지 않습니다."),

    // 같은 상품 코드를 다른 프로젝트가 이미 출시했다.
    PRODUCT_CODE_TAKEN("CATALOG-004", HttpStatus.CONFLICT, "다른 프로젝트가 이미 쓰는 상품 코드입니다."),

    PRODUCT_NOT_FOUND("CATALOG-005", HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다."),
    INVALID_PAGE("CATALOG-006", HttpStatus.BAD_REQUEST, "page는 0~10000, size는 1~100이어야 합니다."),

    // Spring이 컨트롤러에 닿기 전에 거절한 요청(깨진 JSON, 빠진 필드, 없는 경로, 지원하지 않는 메서드 등). 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("CATALOG-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 본문 형식을 확인해 주세요."),

    // 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("CATALOG-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
