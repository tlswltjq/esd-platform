package com.esd.studio.domain

// 입력이 어긴 규칙. 입력값은 담지 않는다.
enum class InputViolation {
    INVALID_PRODUCT_CODE,
    INVALID_TITLE,
    INVALID_SHORT_DESCRIPTION,
    INVALID_CONTENT,
    INVALID_PRICE,
    INVALID_URL,
    INVALID_GENRES,
    INVALID_BUILD,
    INVALID_PAGE,
}

// 입력이 규칙에 맞지 않는다.
class InvalidInputException(val violation: InputViolation) : RuntimeException(violation.name)

// 그런 프로젝트가 없다. id의 모양이 틀린 경우도 같다.
class ProjectNotFoundException : RuntimeException("PROJECT_NOT_FOUND")

// 남의 프로젝트다.
class NotProjectOwnerException : RuntimeException("NOT_PROJECT_OWNER")

// 이미 쓰이는 상품 코드다.
class DuplicateProductCodeException : RuntimeException("DUPLICATE_PRODUCT_CODE")

// 요청이 본 버전과 지금 버전이 다르다. 그 사이에 내용이 바뀌었다.
class StaleContentVersionException : RuntimeException("STALE_CONTENT_VERSION")

// 이 프로젝트에 이미 있는 빌드 버전이다.
class DuplicateBuildVersionException : RuntimeException("DUPLICATE_BUILD_VERSION")

// 심사를 요청하기에 채워지지 않은 것이 있다.
class NotReadyForReviewException : RuntimeException("NOT_READY_FOR_REVIEW")

// 다른 버전의 심사가 진행 중이다.
class ReviewInProgressException : RuntimeException("REVIEW_IN_PROGRESS")

// 심사 서비스(review)가 심사 요청을 받지 못했다. 닿지 못함, 시간 초과, 거절을 구분하지 않는다.
class ReviewUnavailableException(cause: Throwable) : RuntimeException("REVIEW_UNAVAILABLE", cause)

// review가 알린 결과의 심사 요청이 없다. id의 모양이 틀린 경우도 같다.
class ReviewRequestNotFoundException : RuntimeException("REVIEW_REQUEST_NOT_FOUND")

// 이미 다른 결과가 남아 있다. 한번 남은 결과는 바뀌지 않는다.
class ReviewAlreadyDecidedException : RuntimeException("REVIEW_ALREADY_DECIDED")

// review가 알린 결과의 값이 맞지 않는다. 입력값은 담지 않는다.
class InvalidReviewResultException : RuntimeException("INVALID_REVIEW_RESULT")

// 지금 버전이 승인된 심사 요청이 없다. 심사 전, 심사 중, 반려, 승인 뒤 수정이 모두 여기에 든다.
class NotApprovedForReleaseException : RuntimeException("NOT_APPROVED_FOR_RELEASE")

// catalog 서비스가 출시를 받지 못했다. 연결 실패, 타임아웃, 거절을 구분하지 않는다.
class CatalogUnavailableException(cause: Throwable) : RuntimeException("CATALOG_UNAVAILABLE", cause)
