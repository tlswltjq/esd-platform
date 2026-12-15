package com.esd.gateway.authn

// 액세스 토큰이 없거나 유효하지 않다. 어느 쪽인지는 담지 않는다.
class UnauthenticatedException : RuntimeException("UNAUTHENTICATED")
