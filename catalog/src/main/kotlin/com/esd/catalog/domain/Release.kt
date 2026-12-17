package com.esd.catalog.domain

import java.time.Instant

// 출시 이력 하나. studio의 출시 요청 하나에 대응한다.
data class Release(
    val id: ReleaseId,
    // studio의 프로젝트 id와 출시한 버전. catalog는 프로젝트를 갖지 않고 값으로만 안다.
    val projectId: String,
    val productCode: String,
    val contentVersion: Long,
    // catalog가 받아 저장한 시각.
    val releasedAt: Instant,
)

// 출시 요청을 받은 결과. 이미 받은 요청이면 created가 false다.
data class ReceivedRelease(
    val release: Release,
    val created: Boolean,
)

// 출시 요청의 id 모양이나 값이 맞지 않는다. 입력값은 담지 않는다.
class InvalidReleaseException : RuntimeException("INVALID_RELEASE")

// 같은 상품 코드를 다른 프로젝트가 이미 출시했다.
class ProductCodeTakenException : RuntimeException("PRODUCT_CODE_TAKEN")
