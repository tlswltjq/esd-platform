package com.esd.catalog.domain

// 출시하는 내용. 승인된 심사 요청의 스냅샷을 studio가 그대로 넘긴다.
// studio의 ReviewSnapshot과 필드가 같다. 코드는 공유하지 않고 필드 이름과 뜻만 맞춘다.
// JSON으로 product.snapshot에 저장한다. 필드를 지우거나 뜻을 바꾸지 않는다.
data class ReleaseSnapshot(
    val projectId: String,
    val productCode: String,
    val ownerId: String,
    val contentVersion: Long,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val content: String,
    val price: Long,
    val currency: String,
    val genres: List<String>,
    val buildId: String,
    val buildVersion: String,
    val buildFileName: String,
    val buildFileSize: Long,
    val buildChecksum: String,
)
