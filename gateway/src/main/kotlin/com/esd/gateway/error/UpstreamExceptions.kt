package com.esd.gateway.error

// 뒤 서비스에 닿지 못했거나 알아들을 수 없는 답을 받았다. 502로 답한다.
class UpstreamUnreachableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

// 뒤 서비스가 시간 안에 답하지 않았다. 504로 답한다.
class UpstreamTimeoutException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
