package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.NotApprovedForReleaseException
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.ReleaseRequestAppender
import com.esd.studio.domain.ReleaseRequestId
import com.esd.studio.domain.ReleaseRequestReader
import com.esd.studio.domain.ReleaseSender
import com.esd.studio.domain.RequestedRelease
import com.esd.studio.domain.ReviewRequestReader
import com.esd.studio.domain.StaleContentVersionException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 지금 버전이 승인된 심사 요청을 근거로 출시를 요청한다.
// 승인된 스냅샷을 catalog에 보내고, catalog가 응답하면 출시 요청을 COMPLETED로 저장한다.
@Service
class RequestRelease(
    private val projectReader: ProjectReader,
    private val releaseRequestReader: ReleaseRequestReader,
    private val reviewRequestReader: ReviewRequestReader,
    private val releaseSender: ReleaseSender,
    private val releaseRequestAppender: ReleaseRequestAppender,
) {
    // 프로젝트 행을 잠그고 확인, catalog 호출, 저장을 한 트랜잭션으로 묶는다. 동시에 요청해도 출시 요청은 하나다.
    //
    // catalog 호출이 실패하면 아무것도 저장하지 않는다. "studio에만 있는 출시 요청"은 생기지 않는다.
    // 반대의 틈은 남는다. catalog는 저장했는데 studio의 커밋이 실패하면 catalog에만 출시가 남는다.
    // 다시 요청하면 새 id로 가지만 catalog는 같은 버전이라 상품을 바꾸지 않고 응답하므로 결과는 맞춰진다.
    // catalog의 응답을 기다리는 동안(최대 5초) 행 잠금과 DB 연결을 쥔다. 둘 다 10단계(Outbox)에서 푼다.
    @Transactional
    fun execute(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedRelease {
        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }

        // 이 버전을 이미 출시했으면 그 요청을 돌려준다. catalog를 다시 호출하지 않는다.
        val existing = releaseRequestReader.find(project.id, project.contentVersion)
        if (existing != null) {
            return RequestedRelease(existing, created = false)
        }

        val approved = reviewRequestReader.findApproved(project.id, project.contentVersion)
            ?: throw NotApprovedForReleaseException()

        val id = ReleaseRequestId.generate()
        val releasedAt = releaseSender.send(id, approved.snapshotJson)
        return RequestedRelease(releaseRequestAppender.appendCompleted(id, approved.reviewRequest, releasedAt), created = true)
    }
}
