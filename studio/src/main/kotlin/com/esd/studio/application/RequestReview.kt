package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.BuildReader
import com.esd.studio.domain.NotReadyForReviewException
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.RequestedReview
import com.esd.studio.domain.ReviewInProgressException
import com.esd.studio.domain.ReviewRequestAppender
import com.esd.studio.domain.ReviewRequestReader
import com.esd.studio.domain.ReviewRequestSender
import com.esd.studio.domain.StaleContentVersionException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 지금 내용으로 심사를 요청한다. 요청 시점의 내용은 스냅샷으로 굳는다.
// 새 요청은 review 서비스에 넘긴다. review가 받아야 요청이 성립한다.
// 심사 결과를 받는 일은 아직 없다. 그때까지 요청은 REQUESTED로 남는다.
@Service
class RequestReview(
    private val projectReader: ProjectReader,
    private val reviewRequestReader: ReviewRequestReader,
    private val buildReader: BuildReader,
    private val reviewRequestAppender: ReviewRequestAppender,
    private val reviewRequestSender: ReviewRequestSender,
) {
    // 프로젝트를 잠그고 "진행 중인 요청 확인, 새 요청 저장"을 한 트랜잭션으로 묶는다.
    // 동시에 두 번 눌러도 요청은 하나만 생긴다.
    //
    // review를 부르는 일도 이 트랜잭션 안에서 한다. review가 받지 못하면 예외가 나가 저장이 되돌려진다.
    // 그래서 "studio에는 있는데 review에는 없는 요청"은 생기지 않는다.
    // 반대의 틈은 남는다. review는 받았는데 그 뒤 studio의 커밋이 실패하면 review에만 있는 요청이 된다.
    // 또 review의 답을 기다리는 동안(최대 5초) 이 프로젝트의 행 잠금과 DB 연결을 쥐고 있다.
    // 둘 다 10단계에서 "저장과 알림을 나누는 방법(Outbox)"으로 푼다.
    @Transactional
    fun execute(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedReview {
        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }

        // 같은 내용으로 이미 요청했으면 새로 만들지 않고 그 요청을 돌려준다. review에 다시 넘기지 않는다.
        // 저장된 요청은 review가 받은 것뿐이기 때문이다.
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

        val appended = reviewRequestAppender.append(project, build)
        reviewRequestSender.send(appended.reviewRequest, appended.snapshotJson)
        return RequestedReview(appended.reviewRequest, created = true)
    }
}
