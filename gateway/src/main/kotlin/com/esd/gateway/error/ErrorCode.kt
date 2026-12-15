package com.esd.gateway.error

import org.springframework.http.HttpStatus

// 게이트웨이가 돌려주는 오류 코드의 전체 목록. 코드는 "서비스-번호"이고, 한번 내보낸 코드의 뜻은 바꾸지 않는다.
// detail은 고정 문구다. 입력값이나 예외 메시지를 넣지 않는다.
// 뒤 서비스가 만든 4xx는 여기에 없다. 그 서비스의 코드(예: AUTH-004)가 그대로 나간다.
enum class ErrorCode(
    val code: String,
    val status: HttpStatus,
    val detail: String,
) {
    // 액세스 토큰이 없는 것, 틀린 것, 만료된 것을 구분하지 않는다. 클라이언트가 할 일은 셋 다 다시 로그인이다.
    UNAUTHENTICATED("GATEWAY-001", HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),

    // 라우팅 목록에 없는 경로와 메서드. 뒤 서비스에 그런 API가 있어도 목록에 없으면 여기로 온다.
    NOT_FOUND("GATEWAY-002", HttpStatus.NOT_FOUND, "요청한 주소를 찾을 수 없습니다."),

    // 뒤 서비스에 닿지 못했거나 알아들을 수 없는 답을 받았다.
    UPSTREAM_UNREACHABLE("GATEWAY-003", HttpStatus.BAD_GATEWAY, "일시적인 오류가 발생했습니다."),

    // 뒤 서비스가 시간 안에 답하지 않았다.
    UPSTREAM_TIMEOUT("GATEWAY-004", HttpStatus.GATEWAY_TIMEOUT, "응답이 늦어지고 있습니다. 잠시 후 다시 시도해 주세요."),

    // 뒤 서비스가 5xx로 답했다. 상태 코드는 뒤 서비스의 것을 쓰고, 본문과 코드는 버린다.
    // 어느 서비스가 왜 실패했는지는 밖에 알리지 않는다. traceId로 로그에서 찾는다.
    UPSTREAM_ERROR("GATEWAY-005", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),

    // 뒤 서비스가 4xx로 답했는데 본문이 약속한 모양(problem+json)이 아니다. 상태 코드만 살린다.
    UPSTREAM_REJECTED("GATEWAY-006", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다."),

    // Spring이 라우팅에 닿기 전에 거절한 요청. 상태 코드는 Spring이 정한 것을 쓴다.
    REQUEST_REJECTED("GATEWAY-900", HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다. 주소, 메서드, 본문 형식을 확인해 주세요."),

    // 게이트웨이 안에서 난 예상하지 못한 오류. 원인은 응답에 싣지 않고 로그에만 남긴다.
    INTERNAL_ERROR("GATEWAY-999", HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다."),
}
