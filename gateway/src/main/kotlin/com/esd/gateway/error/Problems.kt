package com.esd.gateway.error

import io.micrometer.tracing.Tracer
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.stereotype.Component

// 오류 응답의 본문을 만든다. traceId는 지금 요청의 것을 넣는다.
@Component
class Problems(
    private val tracer: Tracer,
) {
    fun of(errorCode: ErrorCode, status: HttpStatusCode = errorCode.status): ProblemResponse =
        ProblemResponse(
            title = titleOf(status),
            status = status.value(),
            detail = errorCode.detail,
            code = errorCode.code,
            traceId = currentTraceId(),
        )

    // 뒤 서비스가 준 오류 본문에서 허용한 필드만 옮긴다. 나머지 필드는 버린다.
    // status는 실제 상태 코드로, traceId는 게이트웨이의 것으로 채운다. 약속한 모양이 아니면 null이다.
    fun sanitize(upstream: Map<*, *>, status: HttpStatusCode): ProblemResponse? {
        val detail = upstream["detail"] as? String ?: return null
        val code = upstream["code"] as? String ?: return null
        return ProblemResponse(
            type = upstream["type"] as? String ?: "about:blank",
            title = upstream["title"] as? String ?: titleOf(status),
            status = status.value(),
            detail = detail,
            code = code,
            traceId = currentTraceId(),
        )
    }

    private fun titleOf(status: HttpStatusCode): String = HttpStatus.resolve(status.value())?.reasonPhrase ?: "Error"

    private fun currentTraceId(): String? = tracer.currentSpan()?.context()?.traceId()
}
