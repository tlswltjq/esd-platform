package com.esd.studio.storage

import java.time.Instant

// Data Access 레이어. catalog 서비스에 출시를 넘긴다.
// 다른 서비스를 호출하는 곳이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 HttpCatalogApi다.
interface CatalogApi {
    // 출시 요청을 catalog에 넘기고, catalog가 저장한 출시의 releasedAt을 돌려준다.
    // 2xx와 releasedAt이 있는 본문이 아니면 모두 CatalogCallFailedException이다.
    // catalog는 출시 요청 id에 멱등하다.
    fun sendRelease(releaseRequestId: String, snapshotJson: String): Instant
}

// catalog 호출에 실패했다. 닿지 못함, 시간 초과, 거절, 읽지 못한 응답을 구분하지 않는다.
class CatalogCallFailedException(cause: Throwable?) : RuntimeException("CATALOG_CALL_FAILED", cause)
