package com.esd.payment.api

import com.esd.payment.domain.BalanceLimitExceededException
import com.esd.payment.domain.InsufficientBalanceException
import com.esd.payment.domain.InvalidChargeRequestException
import com.esd.payment.domain.InvalidPaymentRequestException
import com.esd.payment.domain.OrderExpiredException
import com.esd.payment.domain.OrderNotFoundException
import com.esd.payment.domain.OrderNotPayableException
import com.esd.payment.domain.OrderResultRejectedException
import com.esd.payment.domain.OrderUnavailableException
import com.esd.payment.domain.PaymentNotFoundException
import com.esd.payment.domain.RequestIdReusedException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

// 모든 오류를 같은 모양(RFC 9457 Problem Details, application/problem+json)으로 돌려준다.
// 응답에는 ErrorCode의 고정 문구만 싣는다. 입력값, 예외 메시지, 경로는 싣지 않는다.
// 인증과 권한의 오류(401, 403)는 컨트롤러에 닿기 전에 Security가 거절해서 여기를 거치지 않는다. SecurityProblemHandler가 같은 모양으로 답한다.
// ResponseEntityExceptionHandler를 상속해 Spring 내장 오류(깨진 JSON, 없는 경로 등)도 여기를 거치게 한다.
@RestControllerAdvice
class ApiExceptionHandler(
    private val problems: Problems,
) : ResponseEntityExceptionHandler() {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(InvalidChargeRequestException::class)
    fun invalidChargeRequest(e: InvalidChargeRequestException): ResponseEntity<Any> = respond(ErrorCode.INVALID_CHARGE_REQUEST)

    @ExceptionHandler(RequestIdReusedException::class)
    fun requestIdReused(e: RequestIdReusedException): ResponseEntity<Any> = respond(ErrorCode.REQUEST_ID_REUSED)

    @ExceptionHandler(BalanceLimitExceededException::class)
    fun balanceLimitExceeded(e: BalanceLimitExceededException): ResponseEntity<Any> = respond(ErrorCode.BALANCE_LIMIT_EXCEEDED)

    @ExceptionHandler(InvalidPaymentRequestException::class)
    fun invalidPaymentRequest(e: InvalidPaymentRequestException): ResponseEntity<Any> = respond(ErrorCode.INVALID_PAYMENT_REQUEST)

    @ExceptionHandler(OrderNotFoundException::class)
    fun orderNotFound(e: OrderNotFoundException): ResponseEntity<Any> = respond(ErrorCode.ORDER_NOT_FOUND)

    @ExceptionHandler(OrderExpiredException::class)
    fun orderExpired(e: OrderExpiredException): ResponseEntity<Any> = respond(ErrorCode.ORDER_EXPIRED)

    @ExceptionHandler(OrderNotPayableException::class)
    fun orderNotPayable(e: OrderNotPayableException): ResponseEntity<Any> = respond(ErrorCode.ORDER_NOT_PAYABLE)

    @ExceptionHandler(InsufficientBalanceException::class)
    fun insufficientBalance(e: InsufficientBalanceException): ResponseEntity<Any> = respond(ErrorCode.INSUFFICIENT_BALANCE)

    @ExceptionHandler(PaymentNotFoundException::class)
    fun paymentNotFound(e: PaymentNotFoundException): ResponseEntity<Any> = respond(ErrorCode.PAYMENT_NOT_FOUND)

    // 원인은 HttpOrderPaymentSender가 이미 로그에 남겼다.
    @ExceptionHandler(OrderUnavailableException::class, OrderResultRejectedException::class)
    fun orderUnavailable(e: RuntimeException): ResponseEntity<Any> = respond(ErrorCode.ORDER_UNAVAILABLE)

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
    ): ResponseEntity<Any> = ResponseEntity.status(status)
        .headers(headers)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problems.body(errorCode, status))
}
