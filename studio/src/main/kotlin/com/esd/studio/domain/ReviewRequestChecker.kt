package com.esd.studio.domain

import com.esd.studio.storage.BuildRepository
import org.springframework.stereotype.Component

// Implement 레이어. 심사를 요청할 수 있는지 확인한다(check = 확인하다).
// 프로젝트 행을 잠근 트랜잭션 안에서 호출한다. 그래야 확인한 뒤 저장할 때까지 상태가 바뀌지 않는다.
@Component
class ReviewRequestChecker(
    private val reviewRequestReader: ReviewRequestReader,
    private val buildRepository: BuildRepository,
) {
    // 같은 내용으로 이미 요청해 진행 중인 심사 요청을 찾는다. 있으면 새로 만들지 않고 그것을 돌려주면 된다. 없으면 null이다.
    //   요청이 본 버전이 지금 버전과 다르다          -> StaleContentVersionException
    //   다른 버전으로 요청한 심사가 진행 중이다       -> ReviewInProgressException
    fun findSameRequest(project: Project, contentVersion: Long): ReviewRequest? {
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }
        val active = reviewRequestReader.findActive(project.id) ?: return null
        if (active.contentVersion != project.contentVersion) {
            throw ReviewInProgressException()
        }
        return active
    }

    // 심사에 올릴 빌드를 돌려준다. 프로젝트가 심사를 요청할 상태가 아니거나 빌드가 없으면 NotReadyForReviewException이다.
    fun getReviewableBuild(project: Project): Build {
        if (!project.isReadyForReview()) {
            throw NotReadyForReviewException()
        }
        return project.currentBuildId?.let { buildRepository.find(it) } ?: throw NotReadyForReviewException()
    }
}
