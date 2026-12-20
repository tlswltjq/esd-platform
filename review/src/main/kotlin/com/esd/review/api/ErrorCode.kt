package com.esd.review.api

import org.springframework.http.HttpStatus

// review가 돌려주는 오류 코드의 전체 목록. 코드는 "서비스-번호"이고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
// detail은 고정 문구다. 입력값이나 예외 메시지를 넣지 않는다.
enum class ErrorCode(
    val code: String,
    val status: HttpStatus,
    val detail: String,
) {
    // 내부 토큰이 없거나 확인에 실패했다. 이유(서명, 만료, 대상, 발급자)는 구분하지 않는다.
    UNAUTHENTICATED("REVIEW-001", HttpStatus.UNAUTHORIZED, "인증 정보가 없거나 올바르지 않습니다."),

    // 누구인지는 확인됐지만 이 경로를 쓸 수 있는 쪽이 아니다.
    FORBIDDEN("REVIEW-002", HttpStatus.FORBIDDEN, "이 경로를 쓸 권한이 없습니다."),
    // REVIEW-003은 쓰지 않는다. studio가 HTTP로 넘긴 심사 요청의 값이 틀렸을 때의 400이었고,
    // 심사 요청을 Kafka로 받으면서 없어졌다(#449). 받을 수 없는 요청은 거절 이벤트로 되돌린다.
    REVIEW_NOT_FOUND("REVIEW-004", HttpStatus.NOT_FOUND, "심사를 찾을 수 없습니다."),
    INVALID_PAGE("REVIEW-005", HttpStatus.BAD_REQUEST, "page는 0~10000, size는 1~100이어야 합니다."),

    // 이미 다른 판정이 남아 있다. 같은 판정을 다시 보낸 것은 오류가 아니다.
    REVIEW_ALREADY_DECIDED("REVIEW-006", HttpStatus.CONFLICT, "이미 판정이 끝난 심사입니다."),
    INVALID_REJECTION_REASON("REVIEW-007", HttpStatus.BAD_REQUEST, "반려 사유는 1~2000자여야 합니다."),

    // REVIEW-008은 쓰지 않는다. "판정을 studio에 전하지 못했다"(502)였고, 판정 결과를 outbox로 전달하면서 없어졌다(#408).
    // 다른 뜻으로 다시 쓰지 않는다.

    // Spring이 컨트롤러에 닿기 전에 거절한 요청(깨진 JSON, 빠진 필드, 없는 경로, 지원하지 않는 메서드 등). 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("REVIEW-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 본문 형식을 확인해 주세요."),

    // 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("REVIEW-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
