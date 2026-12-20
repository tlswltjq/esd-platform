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

    // CATALOG-003(출시 요청의 값이 틀림), CATALOG-004(다른 프로젝트의 상품 코드)는 쓰지 않는다. 출시를 Kafka로 받으면서
    // 응답할 곳이 없어졌다. 같은 경우는 거절 이벤트(catalog.release-rejected)의 reason으로 알린다. 번호는 다시 쓰지 않는다.

    PRODUCT_NOT_FOUND("CATALOG-005", HttpStatus.NOT_FOUND, "상품을 찾을 수 없습니다."),
    INVALID_PAGE("CATALOG-006", HttpStatus.BAD_REQUEST, "page는 0~10000, size는 1~100이어야 합니다."),

    // Spring이 컨트롤러에 닿기 전에 거절한 요청(깨진 JSON, 빠진 필드, 없는 경로, 지원하지 않는 메서드 등). 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("CATALOG-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 본문 형식을 확인해 주세요."),

    // 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("CATALOG-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
