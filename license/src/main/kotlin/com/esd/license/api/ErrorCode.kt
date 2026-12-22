package com.esd.license.api

import org.springframework.http.HttpStatus

// license가 돌려주는 오류 코드의 전체 목록. 코드는 "서비스-번호"이고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
// detail은 고정 문구다. 입력값이나 예외 메시지를 넣지 않는다.
enum class ErrorCode(
    val code: String,
    val status: HttpStatus,
    val detail: String,
) {
    // 게이트웨이가 서명한 내부 토큰이 없거나 확인에 실패했다. 이유(서명, 만료, 대상)는 구분하지 않는다.
    // 게이트웨이를 거친 요청에서는 나오지 않는다. license에 직접 닿은 요청이 받는다.
    UNAUTHENTICATED("LICENSE-001", HttpStatus.UNAUTHORIZED, "인증 정보가 없거나 올바르지 않습니다."),
    // 누구인지는 확인됐지만 이 경로를 쓸 수 있는 쪽이 아니다(구매자가 아닌 계정, 다른 서비스).
    FORBIDDEN("LICENSE-002", HttpStatus.FORBIDDEN, "이 경로를 쓸 권한이 없습니다."),

    INVALID_PAGE("LICENSE-003", HttpStatus.BAD_REQUEST, "page는 0 이상 10000 이하, size는 1 이상 100 이하여야 합니다."),
    // 없는 구매분, 남의 구매분, id 형식 오류를 구분하지 않는다.
    LICENSE_NOT_FOUND("LICENSE-004", HttpStatus.NOT_FOUND, "구매분을 찾을 수 없습니다."),
    // 같은 게임의 등록된 구매분이 이미 있다. 이 구매분은 보관함에 그대로 남는다.
    ALREADY_OWNED("LICENSE-005", HttpStatus.CONFLICT, "이미 보유한 게임입니다."),

    // Spring이 컨트롤러에 닿기 전에 거절한 요청(깨진 JSON, 없는 경로, 지원하지 않는 메서드 등). 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("LICENSE-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 본문 형식을 확인해 주세요."),

    // 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("LICENSE-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
