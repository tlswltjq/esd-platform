package com.esd.studio.domain

// 빌드의 기록. 파일 자체는 아직 받지 않는다(이슈 #308).
data class Build(
    val id: BuildId,
    val projectId: ProjectId,
    // 창작자가 붙인 버전 문자열. 프로젝트 안에서 유일하다.
    val version: String,
    val fileName: String,
    val fileSize: Long,
    // SHA-256의 16진수 64자(소문자).
    val checksum: String,
)

// 요청으로 들어온, 아직 검증하지 않은 빌드 기록.
data class BuildInput(
    val version: String,
    val fileName: String,
    val fileSize: Long,
    val checksum: String,
)

// 검증을 거친, 아직 저장하지 않은 빌드(BuildInputValidator).
data class NewBuild(
    val version: String,
    val fileName: String,
    val fileSize: Long,
    val checksum: String,
)
