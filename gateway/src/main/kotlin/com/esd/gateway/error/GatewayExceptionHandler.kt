package com.esd.gateway.error

import com.esd.gateway.authn.UnauthenticatedException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

// 게이트웨이가 스스로 만드는 오류를 모두 같은 모양(application/problem+json)으로 돌려준다.
// 응답에는 ErrorCode의 고정 문구만 싣는다. 원인은 로그에 남기고 traceId로 잇는다.
@RestControllerAdvice
class GatewayExceptionHandler(
    private val problems: Problems,
) : ResponseEntityExceptionHandler() {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(UnauthenticatedException::class)
    fun unauthenticated(e: UnauthenticatedException): ResponseEntity<Any> {
        // 401에는 어떤 방식으로 인증하는지 알려 주는 헤더를 싣는다(RFC 6750).
        val headers = HttpHeaders()
        headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        return respond(ErrorCode.UNAUTHENTICATED, headers = headers)
    }

    @ExceptionHandler(UpstreamUnreachableException::class)
    fun upstreamUnreachable(e: UpstreamUnreachableException): ResponseEntity<Any> {
        log.warn("뒤 서비스에 닿지 못했다: {}", rootCauseOf(e))
        return respond(ErrorCode.UPSTREAM_UNREACHABLE)
    }

    @ExceptionHandler(UpstreamTimeoutException::class)
    fun upstreamTimeout(e: UpstreamTimeoutException): ResponseEntity<Any> {
        log.warn("뒤 서비스가 시간 안에 답하지 않았다: {}", rootCauseOf(e))
        return respond(ErrorCode.UPSTREAM_TIMEOUT)
    }

    // 위에서 잡지 않은 모든 예외.
    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception): ResponseEntity<Any> {
        log.error("처리하지 못한 예외", e)
        return respond(ErrorCode.INTERNAL_ERROR)
    }

    // Spring 내장 오류는 모두 여기로 모인다. 라우팅 목록에 없는 경로도 여기로 온다.
    // Spring이 만든 본문은 버리고 상태 코드만 살려 고정 문구로 다시 만든다.
    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        if (statusCode.is5xxServerError) {
            log.error("처리하지 못한 예외", ex)
            return respond(ErrorCode.INTERNAL_ERROR, headers = headers)
        }
        if (statusCode.value() == HttpStatus.NOT_FOUND.value()) {
            return respond(ErrorCode.NOT_FOUND, headers = headers)
        }
        return respond(ErrorCode.REQUEST_REJECTED, statusCode, headers)
    }

    private fun respond(
        errorCode: ErrorCode,
        status: HttpStatusCode = errorCode.status,
        headers: HttpHeaders = HttpHeaders.EMPTY,
    ): ResponseEntity<Any> =
        ResponseEntity.status(status)
            .headers(headers)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problems.of(errorCode, status))

    // 로그에는 원인의 종류와 메시지만 남긴다. 닿지 못한 주소가 여기에 들어 있다.
    private fun rootCauseOf(e: Throwable): String {
        val root = generateSequence(e) { it.cause }.last()
        return "${root.javaClass.simpleName}: ${root.message}"
    }
}
