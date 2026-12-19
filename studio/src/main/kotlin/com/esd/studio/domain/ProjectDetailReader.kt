package com.esd.studio.domain

import com.esd.studio.storage.BuildRepository
import org.springframework.stereotype.Component

// Implement 레이어. 프로젝트 하나를 보여 줄 때 함께 내보내는 값(현재 빌드, 최근 심사 요청, 최근 출시 요청)을 모은다.
@Component
class ProjectDetailReader(
    private val buildRepository: BuildRepository,
    private val reviewRequestReader: ReviewRequestReader,
    private val releaseRequestReader: ReleaseRequestReader,
) {
    fun read(project: Project): ProjectDetail = ProjectDetail(
        project = project,
        currentBuild = project.currentBuildId?.let { buildRepository.find(it) },
        latestReviewRequest = reviewRequestReader.findLatest(project.id),
        latestReleaseRequest = releaseRequestReader.findLatest(project.id),
    )
}
