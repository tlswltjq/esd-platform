package com.esd.auth.api

import com.esd.auth.domain.DuplicateEmailException
import com.esd.auth.domain.InvalidSignupInputException
import org.springframework.http.HttpStatus
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice

// 예외를 HTTP 응답으로 바꾼다. 응답에는 입력값(이메일, 비밀번호)을 넣지 않는다.
@RestControllerAdvice
class ApiExceptionHandler {
    @ExceptionHandler(InvalidSignupInputException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun invalidInput(e: InvalidSignupInputException): ErrorResponse =
        ErrorResponse(code = "INVALID_INPUT", message = e.reason)

    // JSON이 깨졌거나 필수 필드가 빠진 요청.
    @ExceptionHandler(HttpMessageNotReadableException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun unreadableBody(e: HttpMessageNotReadableException): ErrorResponse =
        ErrorResponse(code = "INVALID_INPUT", message = "요청 본문을 읽을 수 없습니다.")

    @ExceptionHandler(DuplicateEmailException::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun duplicateEmail(e: DuplicateEmailException): ErrorResponse =
        ErrorResponse(code = "DUPLICATE_EMAIL", message = "이미 가입된 이메일입니다.")
}
