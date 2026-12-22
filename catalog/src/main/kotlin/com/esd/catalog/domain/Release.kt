package com.esd.catalog.domain

// 확인을 마친 출시 요청. studio가 발행한 것 중 catalog가 받을 수 있는 것이다.
// 출시 요청 하나가 출시 이력(table product_release) 한 행이 된다.
data class ReleaseRequest(
    // studio가 만든 출시 요청 id. catalog도 이 값을 출시의 id로 쓴다.
    val releaseId: ReleaseId,
    val snapshot: ReleaseSnapshot,
)
