package com.esd.studio.api

import org.springframework.http.HttpStatus

// studio가 돌려주는 오류 코드의 전체 목록. 코드는 "서비스-번호"이고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
// detail은 고정 문구다. 입력값이나 예외 메시지를 넣지 않는다.
enum class ErrorCode(
    val code: String,
    val status: HttpStatus,
    val detail: String,
) {
    // 게이트웨이가 서명한 내부 토큰이 없거나 확인에 실패했다. 이유(서명, 만료, 대상)는 구분하지 않는다.
    // 게이트웨이를 거친 요청에서는 나오지 않는다. studio에 직접 닿은 요청이 받는다.
    UNAUTHENTICATED("STUDIO-001", HttpStatus.UNAUTHORIZED, "인증 정보가 없거나 올바르지 않습니다."),
    // 누구인지는 확인됐지만 이 경로를 쓸 수 있는 쪽이 아니다(창작자가 아닌 계정, 다른 서비스).
    FORBIDDEN("STUDIO-002", HttpStatus.FORBIDDEN, "이 경로를 쓸 권한이 없습니다."),
    PROJECT_NOT_FOUND("STUDIO-003", HttpStatus.NOT_FOUND, "프로젝트를 찾을 수 없습니다."),
    NOT_PROJECT_OWNER("STUDIO-004", HttpStatus.FORBIDDEN, "내 프로젝트가 아닙니다."),

    INVALID_PRODUCT_CODE("STUDIO-005", HttpStatus.BAD_REQUEST, "상품 코드는 영문 또는 숫자로 시작하고 영문, 숫자, 점, 밑줄, 하이픈으로 1~50자여야 합니다."),
    DUPLICATE_PRODUCT_CODE("STUDIO-006", HttpStatus.CONFLICT, "이미 쓰이는 상품 코드입니다."),
    INVALID_TITLE("STUDIO-007", HttpStatus.BAD_REQUEST, "제목은 1~200자여야 합니다."),
    INVALID_SHORT_DESCRIPTION("STUDIO-008", HttpStatus.BAD_REQUEST, "짧은 소개는 500자 이하여야 합니다."),
    INVALID_CONTENT("STUDIO-009", HttpStatus.BAD_REQUEST, "본문은 100000자 이하여야 합니다."),
    INVALID_PRICE("STUDIO-010", HttpStatus.BAD_REQUEST, "가격은 0 이상이어야 합니다."),
    INVALID_URL("STUDIO-011", HttpStatus.BAD_REQUEST, "썸네일과 영상 주소는 http 또는 https 주소로 1000자 이하여야 합니다."),
    INVALID_GENRES("STUDIO-012", HttpStatus.BAD_REQUEST, "장르는 알려진 코드로 중복 없이 최대 3개까지 고를 수 있습니다."),

    // 요청이 본 버전과 지금 버전이 다르다. 다시 조회한 뒤 요청해야 한다.
    STALE_CONTENT_VERSION("STUDIO-013", HttpStatus.CONFLICT, "그 사이에 내용이 바뀌었습니다. 다시 조회해 주세요."),
    INVALID_BUILD("STUDIO-014", HttpStatus.BAD_REQUEST, "빌드 버전은 1~100자, 파일 이름은 1~255자, 크기는 1 이상, 체크섬은 SHA-256의 16진수 64자여야 합니다."),
    DUPLICATE_BUILD_VERSION("STUDIO-015", HttpStatus.CONFLICT, "이 프로젝트에 이미 있는 빌드 버전입니다."),
    NOT_READY_FOR_REVIEW("STUDIO-016", HttpStatus.CONFLICT, "제목, 짧은 소개, 본문, 썸네일, 빌드, 장르(1~3개)를 준비해 주세요."),
    REVIEW_IN_PROGRESS("STUDIO-017", HttpStatus.CONFLICT, "이전 내용의 심사가 진행 중입니다."),
    // 심사 서비스(review)가 심사 요청을 받지 못했다. 요청은 저장되지 않았다. 같은 요청을 다시 보내면 된다.
    REVIEW_UNAVAILABLE("STUDIO-019", HttpStatus.BAD_GATEWAY, "심사 서비스에 요청을 전하지 못했습니다. 잠시 뒤 다시 요청해 주세요."),
    INVALID_PAGE("STUDIO-018", HttpStatus.BAD_REQUEST, "page는 0~10000, size는 1~100이어야 합니다."),

    // review가 알린 심사 결과에 관한 오류. review에게 답한다.
    REVIEW_REQUEST_NOT_FOUND("STUDIO-020", HttpStatus.NOT_FOUND, "심사 요청을 찾을 수 없습니다."),
    REVIEW_ALREADY_DECIDED("STUDIO-021", HttpStatus.CONFLICT, "이미 다른 결과가 남은 심사 요청입니다."),
    INVALID_REVIEW_RESULT("STUDIO-022", HttpStatus.BAD_REQUEST, "심사 결과의 값이 올바르지 않습니다."),

    // 지금 버전이 승인된 심사 요청이 없다(심사 전, 심사 중, 반려, 승인 뒤 수정).
    NOT_APPROVED_FOR_RELEASE("STUDIO-023", HttpStatus.CONFLICT, "지금 내용이 심사에서 승인되어야 출시할 수 있습니다."),

    // catalog 호출에 실패했다. 출시 요청은 저장되지 않았다. 같은 요청을 다시 보내면 된다.
    CATALOG_UNAVAILABLE("STUDIO-024", HttpStatus.BAD_GATEWAY, "출시를 처리하지 못했습니다. 잠시 뒤 다시 요청해 주세요."),

    // Spring이 컨트롤러에 닿기 전에 거절한 요청(깨진 JSON, 없는 경로, 지원하지 않는 메서드 등). 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("STUDIO-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 본문 형식을 확인해 주세요."),

    // 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("STUDIO-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
