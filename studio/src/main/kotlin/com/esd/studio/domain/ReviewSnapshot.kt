package com.esd.studio.domain

// 심사 요청 시점의 프로젝트 내용. JSON으로 바꿔 review_request.snapshot에 저장한다.
// 요청 뒤에 프로젝트를 고쳐도 심사 대상은 이 값으로 남는다. 필드를 지우거나 뜻을 바꾸지 않는다.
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
) {
    companion object {
        // 가격은 원(KRW) 하나만 다룬다.
        const val CURRENCY = "KRW"

        fun of(project: Project, build: Build): ReviewSnapshot = ReviewSnapshot(
            projectId = project.id.value,
            productCode = project.productCode,
            ownerId = project.ownerId.value,
            contentVersion = project.contentVersion,
            title = project.storePage.title,
            shortDescription = project.storePage.shortDescription,
            thumbnailUrl = project.storePage.thumbnailUrl,
            videoUrl = project.storePage.videoUrl,
            content = project.storePage.content,
            price = project.storePage.price,
            currency = CURRENCY,
            genres = project.storePage.genres.map { it.name },
            buildId = build.id.value,
            buildVersion = build.version,
            buildFileName = build.fileName,
            buildFileSize = build.fileSize,
            buildChecksum = build.checksum,
        )
    }
}
