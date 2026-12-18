package com.esd.gateway.routing

import org.springframework.boot.context.properties.ConfigurationProperties

// 뒤 서비스 store의 주소. 환경 변수로 받는다(application.yml).
// store의 조회 API는 익명이라 내부 토큰을 싣지 않는다. 그래서 서명 키가 없다.
@ConfigurationProperties("gateway.store")
class StoreServiceProperties(
    val url: String,
)
