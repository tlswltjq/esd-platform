package com.esd.gateway.error

// 오류 응답 본문. RFC 9457(Problem Details)의 필드에 code와 traceId를 더했다. application/problem+json으로 보낸다.
// 뒤 서비스(auth)의 오류 응답과 같은 모양이다. 코드를 공유하지 않으므로 여기에 다시 적는다.
class ProblemResponse(
    val type: String = "about:blank",
    val title: String,
    val status: Int,
    val detail: String,
    val code: String,
    // 이 요청의 로그를 찾는 열쇠. 게이트웨이가 시작한 값이고 뒤 서비스의 로그에도 같은 값이 찍힌다.
    val traceId: String?,
)
