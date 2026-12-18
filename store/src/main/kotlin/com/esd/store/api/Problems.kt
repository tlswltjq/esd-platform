package com.esd.store.api

import io.micrometer.tracing.Tracer
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.stereotype.Component

// 오류 응답의 본문을 만든다.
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
