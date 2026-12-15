package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.BuildReader
import com.esd.studio.domain.NotReadyForReviewException
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.RequestedReview
import com.esd.studio.domain.ReviewInProgressException
import com.esd.studio.domain.ReviewRequestAppender
import com.esd.studio.domain.ReviewRequestReader
import com.esd.studio.domain.StaleContentVersionException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 지금 내용으로 심사를 요청한다. 요청 시점의 내용은 스냅샷으로 굳는다.
// 심사 결과를 받는 일은 review 단계에서 더한다. 그때까지 요청은 REQUESTED로 남는다.
@Service
class RequestReview(
    private val projectReader: ProjectReader,
    private val reviewRequestReader: ReviewRequestReader,
    private val buildReader: BuildReader,
    private val reviewRequestAppender: ReviewRequestAppender,
) {
    // 프로젝트를 잠그고 "진행 중인 요청 확인, 새 요청 저장"을 한 트랜잭션으로 묶는다.
    // 동시에 두 번 눌러도 요청은 하나만 생긴다.
    @Transactional
    fun execute(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedReview {
        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }

        // 같은 내용으로 이미 요청했으면 새로 만들지 않고 그 요청을 돌려준다.
        val active = reviewRequestReader.findActive(project.id)
        if (active != null) {
            if (active.contentVersion != project.contentVersion) {
                throw ReviewInProgressException()
            }
            return RequestedReview(active, created = false)
        }

        if (!project.isReadyForReview()) {
            throw NotReadyForReviewException()
        }
        val build = project.currentBuildId?.let { buildReader.find(it) } ?: throw NotReadyForReviewException()

        return RequestedReview(reviewRequestAppender.append(project, build), created = true)
    }
}
