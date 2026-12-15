package com.esd.review.domain

// 심사 요청 시점의 프로젝트 내용. studio가 넘긴 값이고, 심사자는 이 값을 보고 판정한다.
// studio의 ReviewSnapshot과 필드가 같다. 코드는 공유하지 않고, 약속(필드 이름과 뜻)을 공유한다.
// JSON으로 바꿔 review.snapshot에 저장한다. 필드를 지우거나 뜻을 바꾸지 않는다.
data class ReviewSnapshot(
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
