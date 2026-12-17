package com.esd.studio.api

import com.esd.studio.domain.CatalogUnavailableException
import com.esd.studio.domain.DuplicateBuildVersionException
import com.esd.studio.domain.DuplicateProductCodeException
import com.esd.studio.domain.InputViolation
import com.esd.studio.domain.InvalidInputException
import com.esd.studio.domain.NotApprovedForReleaseException
import com.esd.studio.domain.NotProjectOwnerException
import com.esd.studio.domain.NotReadyForReviewException
import com.esd.studio.domain.ProjectNotFoundException
import com.esd.studio.domain.InvalidReviewResultException
import com.esd.studio.domain.ReviewAlreadyDecidedException
import com.esd.studio.domain.ReviewInProgressException
import com.esd.studio.domain.ReviewRequestNotFoundException
import com.esd.studio.domain.ReviewUnavailableException
import com.esd.studio.domain.StaleContentVersionException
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

    @ExceptionHandler(InvalidInputException::class)
    fun invalidInput(e: InvalidInputException): ResponseEntity<Any> {
        val errorCode = when (e.violation) {
            InputViolation.INVALID_PRODUCT_CODE -> ErrorCode.INVALID_PRODUCT_CODE
            InputViolation.INVALID_TITLE -> ErrorCode.INVALID_TITLE
            InputViolation.INVALID_SHORT_DESCRIPTION -> ErrorCode.INVALID_SHORT_DESCRIPTION
            InputViolation.INVALID_CONTENT -> ErrorCode.INVALID_CONTENT
            InputViolation.INVALID_PRICE -> ErrorCode.INVALID_PRICE
            InputViolation.INVALID_URL -> ErrorCode.INVALID_URL
            InputViolation.INVALID_GENRES -> ErrorCode.INVALID_GENRES
            InputViolation.INVALID_BUILD -> ErrorCode.INVALID_BUILD
            InputViolation.INVALID_PAGE -> ErrorCode.INVALID_PAGE
        }
        return respond(errorCode)
    }

    @ExceptionHandler(ProjectNotFoundException::class)
    fun projectNotFound(e: ProjectNotFoundException): ResponseEntity<Any> = respond(ErrorCode.PROJECT_NOT_FOUND)

    @ExceptionHandler(NotProjectOwnerException::class)
    fun notProjectOwner(e: NotProjectOwnerException): ResponseEntity<Any> = respond(ErrorCode.NOT_PROJECT_OWNER)

    @ExceptionHandler(DuplicateProductCodeException::class)
    fun duplicateProductCode(e: DuplicateProductCodeException): ResponseEntity<Any> = respond(ErrorCode.DUPLICATE_PRODUCT_CODE)

    @ExceptionHandler(StaleContentVersionException::class)
    fun staleContentVersion(e: StaleContentVersionException): ResponseEntity<Any> = respond(ErrorCode.STALE_CONTENT_VERSION)

    @ExceptionHandler(DuplicateBuildVersionException::class)
    fun duplicateBuildVersion(e: DuplicateBuildVersionException): ResponseEntity<Any> = respond(ErrorCode.DUPLICATE_BUILD_VERSION)

    @ExceptionHandler(NotReadyForReviewException::class)
    fun notReadyForReview(e: NotReadyForReviewException): ResponseEntity<Any> = respond(ErrorCode.NOT_READY_FOR_REVIEW)

    @ExceptionHandler(ReviewRequestNotFoundException::class)
    fun reviewRequestNotFound(e: ReviewRequestNotFoundException): ResponseEntity<Any> = respond(ErrorCode.REVIEW_REQUEST_NOT_FOUND)

    @ExceptionHandler(ReviewAlreadyDecidedException::class)
    fun reviewAlreadyDecided(e: ReviewAlreadyDecidedException): ResponseEntity<Any> = respond(ErrorCode.REVIEW_ALREADY_DECIDED)

    @ExceptionHandler(InvalidReviewResultException::class)
    fun invalidReviewResult(e: InvalidReviewResultException): ResponseEntity<Any> = respond(ErrorCode.INVALID_REVIEW_RESULT)

    @ExceptionHandler(ReviewInProgressException::class)
    fun reviewInProgress(e: ReviewInProgressException): ResponseEntity<Any> = respond(ErrorCode.REVIEW_IN_PROGRESS)

    // 원인은 ReviewClient가 이미 로그에 남겼다.
    @ExceptionHandler(ReviewUnavailableException::class)
    fun reviewUnavailable(e: ReviewUnavailableException): ResponseEntity<Any> = respond(ErrorCode.REVIEW_UNAVAILABLE)

    // 위에서 잡지 않은 모든 예외. 원인은 로그에만 남기고, 응답과는 traceId로 잇는다.
    @ExceptionHandler(NotApprovedForReleaseException::class)
    fun notApprovedForRelease(e: NotApprovedForReleaseException): ResponseEntity<Any> = respond(ErrorCode.NOT_APPROVED_FOR_RELEASE)

    // 원인은 CatalogClient가 로그에 남겼다.
    @ExceptionHandler(CatalogUnavailableException::class)
    fun catalogUnavailable(e: CatalogUnavailableException): ResponseEntity<Any> = respond(ErrorCode.CATALOG_UNAVAILABLE)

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
