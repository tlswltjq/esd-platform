package com.esd.studio.domain

// 프로젝트 하나를 보여 줄 때 함께 내보내는 값.
data class ProjectDetail(
    val project: Project,
    val currentBuild: Build?,
    // 가장 최근의 심사 요청. 없으면 null이다.
    val latestReviewRequest: ReviewRequest?,
    // 가장 높은 버전의 출시 요청. 없으면 null이다.
    val latestReleaseRequest: ReleaseRequest?,
)

// 목록의 한 쪽.
data class ProjectPage(
    val items: List<Project>,
    val page: Int,
    val size: Int,
    val total: Long,
)

// 검증을 거친 목록 조회 조건(ProjectInputValidator).
data class PageQuery(
    val page: Int,
    val size: Int,
)
