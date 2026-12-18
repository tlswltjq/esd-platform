package com.esd.payment.domain

// 충전 요청의 입력이 규칙에 맞지 않는다. 입력값은 담지 않는다.
class InvalidChargeRequestException : RuntimeException("INVALID_CHARGE_REQUEST")

// 같은 멱등 키로 다른 금액의 충전을 요청했다.
class RequestIdReusedException : RuntimeException("REQUEST_ID_REUSED")

// 충전하면 잔액이 상한을 넘는다.
class BalanceLimitExceededException : RuntimeException("BALANCE_LIMIT_EXCEEDED")
