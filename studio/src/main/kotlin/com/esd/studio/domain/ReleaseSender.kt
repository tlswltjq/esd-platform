package com.esd.studio.domain

import java.time.Instant

// Implement 레이어의 port. 출시 요청을 catalog에 넘긴다.
// 다른 서비스 호출이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 Data Access의 HttpReleaseSender다.
interface ReleaseSender {
    // catalog가 출시를 저장한 시각을 돌려준다. catalog가 받지 못하면 CatalogUnavailableException을 던진다.
    // catalog는 출시 요청 id에 멱등하다.
    fun send(releaseRequestId: ReleaseRequestId, snapshotJson: String): Instant
}
