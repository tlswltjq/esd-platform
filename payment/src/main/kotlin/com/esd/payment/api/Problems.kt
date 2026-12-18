package com.esd.payment.api

import io.micrometer.tracing.Tracer
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.stereotype.Component

// 오류 응답의 본문을 만든다. 컨트롤러에서 난 오류(ApiExceptionHandler)와 Security가 거절한 요청(SecurityProblemHandler)이
// 같은 모양으로 답하도록 한곳에 둔다.
@Component
class Problems(
    private val tracer: Tracer,
) {
    fun body(errorCode: ErrorCode, status: HttpStatusCode = errorCode.status): ProblemResponse = ProblemResponse(
        title = HttpStatus.resolve(status.value())?.reasonPhrase ?: "Error",
        status = status.value(),
        detail = errorCode.detail,
        code = errorCode.code,
        traceId = tracer.currentSpan()?.context()?.traceId(),
    )
}
