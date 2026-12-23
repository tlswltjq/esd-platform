package com.esd.license.domain

// 결제 완료의 값이 규칙에 맞지 않는다. 다시 읽어도 같으므로 그 메시지는 넘긴다.
class InvalidPaidOrderException : RuntimeException()

// 그 주문의 구매분이 이미 있다. LicenseRepository가 유일 제약 위반을 이것으로 바꾼다.
class DuplicateOrderLicenseException : RuntimeException()
