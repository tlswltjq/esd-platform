package com.esd.store.domain

import org.springframework.boot.context.properties.ConfigurationProperties

// 동기화 설정(application.yml의 store.sync).
@ConfigurationProperties("store.sync")
class SyncProperties(
    // catalog 목록을 읽는 페이지 크기. catalog가 받는 범위는 1~100이다.
    val pageSize: Int = 100,
) {
    init {
        require(pageSize in 1..100) { "store.sync.page-size는 1~100이어야 합니다." }
    }

    companion object {
        // catalog가 받는 page의 상한.
        const val MAX_PAGE = 10000
    }
}
