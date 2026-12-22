package com.esd.payment.domain

// 충전 요청의 입력이 규칙에 맞지 않는다. 입력값은 담지 않는다.
class InvalidChargeRequestException : RuntimeException("INVALID_CHARGE_REQUEST")

// 같은 멱등 키로 다른 금액의 충전을 요청했다.
class RequestIdReusedException : RuntimeException("REQUEST_ID_REUSED")

// 충전하면 잔액이 상한을 넘는다.
class BalanceLimitExceededException : RuntimeException("BALANCE_LIMIT_EXCEEDED")

// 결제 요청의 입력이 규칙에 맞지 않는다. 입력값은 담지 않는다.
class InvalidPaymentRequestException : RuntimeException("INVALID_PAYMENT_REQUEST")

// order가 주문을 결제에 내주지 않았다. 이유마다 아래 class가 있다.
sealed class OrderRefusedException(message: String) : RuntimeException(message)

// 없는 주문이거나 남의 주문이다. 둘을 구분하지 않는다.
class OrderNotFoundException : OrderRefusedException("ORDER_NOT_FOUND")

// 결제 가능 시간이 지난 주문이다.
class OrderExpiredException : OrderRefusedException("ORDER_EXPIRED")

// 주문의 상태가 결제를 받을 수 없다(이미 끝난 주문 등).
class OrderNotPayableException : OrderRefusedException("ORDER_NOT_PAYABLE")

// 잔액이 결제 금액보다 적다.
class InsufficientBalanceException : RuntimeException("INSUFFICIENT_BALANCE")

// 없는 결제이거나 남의 결제다. 둘을 구분하지 않는다.
class PaymentNotFoundException : RuntimeException("PAYMENT_NOT_FOUND")

// order를 호출하지 못했거나 쓸 수 없는 응답을 받았다. 원인은 로그에만 남긴다.
class OrderUnavailableException(cause: Throwable?) : RuntimeException("ORDER_UNAVAILABLE", cause)

// 그 계정이 그 주문에 만든 취소되지 않은 결제가 이미 있어 새 결제를 만들지 못했다. 응답으로 나가지 않는다. PaymentStarter가 받아 있는 결제를 쓴다.
class ActivePaymentExistsException : RuntimeException("ACTIVE_PAYMENT_EXISTS")

// 같은 주문의 다른 결제 생성과 DB에서 서로 기다리게 되어(deadlock) 이 생성이 되돌려졌다(#518).
// 응답으로 나가지 않는다. PaymentStarter가 받아, 상대가 만든 결제를 읽는다.
class ConcurrentPaymentStartException : RuntimeException("CONCURRENT_PAYMENT_START")
