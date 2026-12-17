package com.esd.studio.api

// 요청 본문들. 값의 규칙은 여기서 보지 않는다. Business가 Implement의 검증 클래스로 확인한다.

data class CreateProjectRequest(
    val productCode: String,
    val title: String,
)

// 스토어 페이지를 통째로 바꾼다. 보내지 않은 썸네일과 영상 주소는 비운다.
data class UpdateStorePageRequest(
    // 내가 본 버전. 지금 버전과 다르면 409다.
    val contentVersion: Long,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String? = null,
    val videoUrl: String? = null,
    val content: String,
    val price: Long,
    val genres: List<String>,
)

data class RegisterBuildRequest(
    val version: String,
    val fileName: String,
    val fileSize: Long,
    val checksum: String,
)

data class RequestReviewRequest(
    // 내가 본 버전. 지금 버전과 다르면 409다.
    val contentVersion: Long,
)

data class RequestReleaseRequest(
    // 내가 본 버전. 지금 버전과 다르면 409다.
    val contentVersion: Long,
)
