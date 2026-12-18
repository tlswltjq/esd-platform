package com.esd.order.api

import com.esd.order.domain.CatalogUnavailableException
import com.esd.order.domain.FreeProductException
import com.esd.order.domain.InvalidOrderRequestException
import com.esd.order.domain.InvalidPageException
import com.esd.order.domain.InvalidPaymentRequestException
import com.esd.order.domain.OrderExpiredException
import com.esd.order.domain.OrderNotPayableException
import com.esd.order.domain.OrderNotFoundException
import com.esd.order.domain.ProductChangedException
import com.esd.order.domain.ProductNotFoundException
import com.esd.order.domain.RequestIdReusedException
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

    @ExceptionHandler(InvalidOrderRequestException::class)
    fun invalidOrderRequest(e: InvalidOrderRequestException): ResponseEntity<Any> = respond(ErrorCode.INVALID_ORDER_REQUEST)

    @ExceptionHandler(ProductNotFoundException::class)
    fun productNotFound(e: ProductNotFoundException): ResponseEntity<Any> = respond(ErrorCode.PRODUCT_NOT_FOUND)

    @ExceptionHandler(ProductChangedException::class)
    fun productChanged(e: ProductChangedException): ResponseEntity<Any> = respond(ErrorCode.PRODUCT_CHANGED)

    @ExceptionHandler(FreeProductException::class)
    fun freeProduct(e: FreeProductException): ResponseEntity<Any> = respond(ErrorCode.FREE_PRODUCT)

    @ExceptionHandler(RequestIdReusedException::class)
    fun requestIdReused(e: RequestIdReusedException): ResponseEntity<Any> = respond(ErrorCode.REQUEST_ID_REUSED)

    @ExceptionHandler(InvalidPageException::class)
    fun invalidPage(e: InvalidPageException): ResponseEntity<Any> = respond(ErrorCode.INVALID_PAGE)

    @ExceptionHandler(OrderNotFoundException::class)
    fun orderNotFound(e: OrderNotFoundException): ResponseEntity<Any> = respond(ErrorCode.ORDER_NOT_FOUND)

    @ExceptionHandler(OrderExpiredException::class)
    fun orderExpired(e: OrderExpiredException): ResponseEntity<Any> = respond(ErrorCode.ORDER_EXPIRED)

    @ExceptionHandler(OrderNotPayableException::class)
    fun orderNotPayable(e: OrderNotPayableException): ResponseEntity<Any> = respond(ErrorCode.ORDER_NOT_PAYABLE)

    @ExceptionHandler(InvalidPaymentRequestException::class)
    fun invalidPaymentRequest(e: InvalidPaymentRequestException): ResponseEntity<Any> = respond(ErrorCode.INVALID_PAYMENT_REQUEST)

    // 원인은 HttpCatalogProductReader가 이미 로그에 남겼다.
    @ExceptionHandler(CatalogUnavailableException::class)
    fun catalogUnavailable(e: CatalogUnavailableException): ResponseEntity<Any> = respond(ErrorCode.CATALOG_UNAVAILABLE)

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
