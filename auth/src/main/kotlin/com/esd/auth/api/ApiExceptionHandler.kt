package com.esd.auth.api

import com.esd.auth.domain.AccountNotFoundException
import com.esd.auth.domain.DuplicateEmailException
import com.esd.auth.domain.DuplicateLoginIdException
import com.esd.auth.domain.InvalidSignupInputException
import com.esd.auth.domain.LoginFailedException
import com.esd.auth.domain.SignupInputViolation
import io.micrometer.tracing.Tracer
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

// 모든 오류를 같은 모양(RFC 9457 Problem Details, application/problem+json)으로 돌려준다.
// 응답에는 ErrorCode의 고정 문구만 싣는다. 입력값, 예외 메시지, 경로는 싣지 않는다.
// ResponseEntityExceptionHandler를 상속해 Spring 내장 오류(깨진 JSON, 없는 경로 등)도 여기를 거치게 한다.
@RestControllerAdvice
class ApiExceptionHandler(
    private val tracer: Tracer,
) : ResponseEntityExceptionHandler() {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(InvalidSignupInputException::class)
    fun invalidInput(e: InvalidSignupInputException): ResponseEntity<Any> {
        val errorCode = when (e.violation) {
            SignupInputViolation.INVALID_LOGIN_ID -> ErrorCode.INVALID_LOGIN_ID
            SignupInputViolation.INVALID_ACCOUNT_TYPE -> ErrorCode.INVALID_ACCOUNT_TYPE
            SignupInputViolation.INVALID_EMAIL -> ErrorCode.INVALID_EMAIL
            SignupInputViolation.PASSWORD_TOO_SHORT -> ErrorCode.PASSWORD_TOO_SHORT
            SignupInputViolation.PASSWORD_TOO_LONG -> ErrorCode.PASSWORD_TOO_LONG
        }
        return respond(errorCode)
    }

    @ExceptionHandler(DuplicateLoginIdException::class)
    fun duplicateLoginId(e: DuplicateLoginIdException): ResponseEntity<Any> = respond(ErrorCode.DUPLICATE_LOGIN_ID)

    @ExceptionHandler(DuplicateEmailException::class)
    fun duplicateEmail(e: DuplicateEmailException): ResponseEntity<Any> = respond(ErrorCode.DUPLICATE_EMAIL)

    @ExceptionHandler(LoginFailedException::class)
    fun loginFailed(e: LoginFailedException): ResponseEntity<Any> = respond(ErrorCode.LOGIN_FAILED)

    @ExceptionHandler(UnauthenticatedException::class)
    fun unauthenticated(e: UnauthenticatedException): ResponseEntity<Any> = respond(ErrorCode.UNAUTHENTICATED)

    @ExceptionHandler(AccountNotFoundException::class)
    fun accountNotFound(e: AccountNotFoundException): ResponseEntity<Any> = respond(ErrorCode.ACCOUNT_NOT_FOUND)

    // 위에서 잡지 않은 모든 예외. 원인은 로그에만 남기고, 응답과는 traceId로 잇는다.
    @ExceptionHandler(Exception::class)
    fun unexpected(e: Exception): ResponseEntity<Any> {
        log.error("처리하지 못한 예외", e)
        return respond(ErrorCode.INTERNAL_ERROR)
    }

    // Spring 내장 오류는 모두 여기로 모인다. Spring이 만든 본문은 요청 값이나 파라미터 이름을 담을 수 있어 버리고,
    // 상태 코드만 살려 고정 문구로 다시 만든다.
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
        return respond(ErrorCode.REQUEST_REJECTED, statusCode, headers)
    }

    private fun respond(
        errorCode: ErrorCode,
        status: HttpStatusCode = errorCode.status,
        headers: HttpHeaders = HttpHeaders.EMPTY,
    ): ResponseEntity<Any> {
        val body = ProblemResponse(
            title = HttpStatus.resolve(status.value())?.reasonPhrase ?: "Error",
            status = status.value(),
            detail = errorCode.detail,
            code = errorCode.code,
            traceId = tracer.currentSpan()?.context()?.traceId(),
        )
        return ResponseEntity.status(status)
            .headers(headers)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(body)
    }
}
