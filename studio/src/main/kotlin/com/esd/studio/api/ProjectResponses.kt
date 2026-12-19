package com.esd.studio.api

import com.esd.studio.domain.Build
import com.esd.studio.domain.Project
import com.esd.studio.domain.ProjectDetail
import com.esd.studio.domain.ProjectPage
import com.esd.studio.domain.ReleaseRequest
import com.esd.studio.domain.ReviewRequest
import java.time.Instant

data class ProjectResponse(
    val id: String,
    val productCode: String,
    // 수정과 심사 요청에 함께 보내는 값.
    val contentVersion: Long,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val videoUrl: String?,
    val content: String,
    val price: Long,
    val genres: List<String>,
    // 아직 빌드가 없으면 null이다.
    val currentBuild: BuildResponse?,
    // 가장 최근의 심사 요청. 없으면 null이다.
    val reviewRequest: ReviewRequestResponse?,
    // 가장 최근의 출시 요청. 없으면 null이다.
    val releaseRequest: ReleaseRequestResponse?,
) {
    companion object {
        fun from(detail: ProjectDetail): ProjectResponse {
            val project = detail.project
            return ProjectResponse(
                id = project.id.value,
                productCode = project.productCode,
                contentVersion = project.contentVersion,
                title = project.storePage.title,
                shortDescription = project.storePage.shortDescription,
                thumbnailUrl = project.storePage.thumbnailUrl,
                videoUrl = project.storePage.videoUrl,
                content = project.storePage.content,
                price = project.storePage.price,
                genres = project.storePage.genres.map { it.name },
                currentBuild = detail.currentBuild?.let { BuildResponse.from(it) },
                reviewRequest = detail.latestReviewRequest?.let { ReviewRequestResponse.from(it) },
                releaseRequest = detail.latestReleaseRequest?.let { ReleaseRequestResponse.from(it) },
            )
        }
    }
}

data class BuildResponse(
    val id: String,
    val version: String,
    val fileName: String,
    val fileSize: Long,
    val checksum: String,
) {
    companion object {
        fun from(build: Build): BuildResponse =
            BuildResponse(build.id.value, build.version, build.fileName, build.fileSize, build.checksum)
    }
}

data class ReviewRequestResponse(
    val id: String,
    val status: String,
    // 심사 대상인 버전. 프로젝트의 지금 버전과 다르면 요청 뒤에 내용을 고친 것이다.
    val contentVersion: Long,
    val createdAt: Instant,
    // 아래 둘은 결과가 나오기 전(REQUESTED)에는 null이다. 반려 사유는 반려에만 있다.
    val decidedAt: Instant?,
    val rejectionReason: String?,
) {
    companion object {
        fun from(reviewRequest: ReviewRequest): ReviewRequestResponse = ReviewRequestResponse(
            id = reviewRequest.id.value,
            status = reviewRequest.status.name,
            contentVersion = reviewRequest.contentVersion,
            createdAt = reviewRequest.createdAt,
            decidedAt = reviewRequest.decidedAt,
            rejectionReason = reviewRequest.rejectionReason,
        )
    }
}

data class ReleaseRequestResponse(
    val id: String,
    val status: String,
    // 출시한 버전. 프로젝트의 지금 버전과 다르면 출시 뒤에 내용을 고친 것이다.
    val contentVersion: Long,
    val reviewRequestId: String,
    val createdAt: Instant,
    // catalog가 출시를 저장한 시각. COMPLETED가 되기 전에는 null이다.
    val releasedAt: Instant?,
) {
    companion object {
        fun from(releaseRequest: ReleaseRequest): ReleaseRequestResponse = ReleaseRequestResponse(
            id = releaseRequest.id.value,
            status = releaseRequest.status.name,
            contentVersion = releaseRequest.contentVersion,
            reviewRequestId = releaseRequest.reviewRequestId.value,
            createdAt = releaseRequest.createdAt,
            releasedAt = releaseRequest.releasedAt,
        )
    }
}

// 목록에는 본문 같은 긴 값을 싣지 않는다.
data class ProjectSummaryResponse(
    val id: String,
    val productCode: String,
    val title: String,
    val contentVersion: Long,
) {
    companion object {
        fun from(project: Project): ProjectSummaryResponse =
            ProjectSummaryResponse(project.id.value, project.productCode, project.storePage.title, project.contentVersion)
    }
}

data class ProjectListResponse(
    val items: List<ProjectSummaryResponse>,
    val page: Int,
    val size: Int,
    // 내 프로젝트의 전체 수.
    val total: Long,
) {
    companion object {
        fun from(page: ProjectPage): ProjectListResponse =
            ProjectListResponse(page.items.map { ProjectSummaryResponse.from(it) }, page.page, page.size, page.total)
    }
}
