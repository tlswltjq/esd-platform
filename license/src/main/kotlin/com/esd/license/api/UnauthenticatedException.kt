package com.esd.license.api

// 내부 토큰이 없거나 확인에 실패했다. 이유는 응답에 싣지 않는다.
class UnauthenticatedException(reason: String) : RuntimeException(reason)
