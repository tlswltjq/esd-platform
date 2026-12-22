package com.esd.license.domain

// 결제 완료의 값이 규칙에 맞지 않는다. 다시 읽어도 같으므로 그 메시지는 넘긴다.
class InvalidPaidOrderException : RuntimeException()

// 그 주문의 구매분이 이미 있다. LicenseRepository가 유일 제약 위반을 이것으로 바꾼다.
class DuplicateOrderLicenseException : RuntimeException()

// page나 size가 받을 수 있는 범위 밖이다.
class InvalidPageException : RuntimeException()

// 그 구매자의 구매분이 아니다. 없는 구매분, 남의 구매분, id 형식 오류를 구분하지 않는다.
class LicenseNotFoundException : RuntimeException()

// 같은 게임의 등록된 구매분이 이미 있다. LicenseRepository가 유일 제약 위반을 이것으로 바꾼다.
class AlreadyOwnedException : RuntimeException()
