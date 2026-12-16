package com.esd.auth.api

import org.springframework.http.HttpStatus

// auth가 돌려주는 오류 코드의 전체 목록. 코드는 "서비스-번호"이고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
// detail은 고정 문구다. 입력값이나 예외 메시지를 넣지 않는다.
enum class ErrorCode(
    val code: String,
    val status: HttpStatus,
    val detail: String,
) {
    INVALID_EMAIL("AUTH-001", HttpStatus.BAD_REQUEST, "이메일 형식이 올바르지 않습니다."),
    PASSWORD_TOO_SHORT("AUTH-002", HttpStatus.BAD_REQUEST, "비밀번호는 12자 이상이어야 합니다."),
    PASSWORD_TOO_LONG("AUTH-003", HttpStatus.BAD_REQUEST, "비밀번호는 UTF-8 기준 72바이트 이하여야 합니다."),
    // 이메일은 같은 계정 타입 안에서만 유일하다.
    DUPLICATE_EMAIL("AUTH-004", HttpStatus.CONFLICT, "같은 계정 타입으로 이미 가입된 이메일입니다."),

    // 없는 아이디와 틀린 비밀번호를 구분하지 않는다. 구분하면 가입 여부를 알려 주게 된다.
    LOGIN_FAILED("AUTH-005", HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다."),

    // 게이트웨이가 서명한 내부 토큰이 없거나 확인에 실패했다. 이유(서명, 만료, 대상)는 구분하지 않는다.
    // 게이트웨이를 거친 요청에서는 나오지 않는다. auth에 직접 닿은 요청이 받는다.
    UNAUTHENTICATED("AUTH-006", HttpStatus.UNAUTHORIZED, "인증 정보가 없거나 올바르지 않습니다."),
    ACCOUNT_NOT_FOUND("AUTH-007", HttpStatus.NOT_FOUND, "계정을 찾을 수 없습니다."),
    INVALID_LOGIN_ID("AUTH-008", HttpStatus.BAD_REQUEST, "아이디는 영문 소문자, 숫자, 밑줄로 4~20자여야 합니다."),
    DUPLICATE_LOGIN_ID("AUTH-009", HttpStatus.CONFLICT, "이미 쓰이는 아이디입니다."),
    INVALID_ACCOUNT_TYPE("AUTH-010", HttpStatus.BAD_REQUEST, "계정 타입은 MEMBER 또는 CREATOR여야 합니다."),

    // 누구인지는 확인됐지만 이 경로를 쓸 수 없다. 지금은 규칙에 적지 않은 경로를 부를 때만 나온다.
    FORBIDDEN("AUTH-011", HttpStatus.FORBIDDEN, "이 경로를 쓸 권한이 없습니다."),

    // Spring이 컨트롤러에 닿기 전에 거절한 요청(깨진 JSON, 없는 경로, 지원하지 않는 메서드 등). 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("AUTH-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 본문 형식을 확인해 주세요."),

    // 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("AUTH-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
