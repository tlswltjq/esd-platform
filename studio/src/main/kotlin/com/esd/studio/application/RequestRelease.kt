package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.NotApprovedException
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.ReleaseRequest
import com.esd.studio.domain.ReleaseRequestAppender
import com.esd.studio.domain.ReleaseRequestId
import com.esd.studio.domain.ReleaseRequestReader
import com.esd.studio.domain.ReleaseSender
import com.esd.studio.domain.ReleaseStatus
import com.esd.studio.domain.RequestedRelease
import com.esd.studio.domain.ReviewRequestReader
import com.esd.studio.domain.StaleContentVersionException
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 승인된 지금 버전을 출시한다. 승인된 심사 요청의 스냅샷을 그대로 catalog에 넘긴다.
// catalog가 저장했다고 응답하면 출시 요청을 COMPLETED로 저장한다.
@Service
class RequestRelease(
    private val projectReader: ProjectReader,
    private val releaseRequestReader: ReleaseRequestReader,
    private val reviewRequestReader: ReviewRequestReader,
    private val releaseSender: ReleaseSender,
    private val releaseRequestAppender: ReleaseRequestAppender,
) {
    // 프로젝트 행 잠금으로 "기존 출시 요청 확인, catalog 호출, 저장"을 직렬화한다. 동시 요청에도 버전마다 하나만 생긴다.
    //
    // catalog 호출이 트랜잭션 안에 있다(RequestReview와 같은 구조). catalog가 실패하면 아무것도 저장되지 않는다.
    // catalog는 저장했는데 studio의 커밋이 실패하면 catalog에만 출시가 남는다. 다시 요청하면 새 id로 넘어가고,
    // catalog는 같은 버전이라 상품을 그대로 둔 채 이력만 하나 더 남긴다. 호출 동안(최대 5초) 행 잠금과 DB 연결을 쥔다.
    // 둘 다 10단계(Outbox)에서 푼다.
    @Transactional
    fun execute(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedRelease {
        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }

        // 멱등하다. 이 버전을 이미 출시했으면 그 요청을 돌려주고 catalog를 다시 호출하지 않는다.
        val existing = releaseRequestReader.find(project.id, project.contentVersion)
        if (existing != null) {
            return RequestedRelease(existing, created = false)
        }

        val approved = reviewRequestReader.findApproved(project.id, project.contentVersion) ?: throw NotApprovedException()

        val id = ReleaseRequestId.generate()
        // DB(timestamptz)는 마이크로초까지 담는다.
        val createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val releasedAt = releaseSender.send(id, approved.snapshotJson)
        val releaseRequest = ReleaseRequest(
            id = id,
            projectId = project.id,
            reviewRequestId = approved.reviewRequestId,
            contentVersion = project.contentVersion,
            status = ReleaseStatus.COMPLETED,
            createdAt = createdAt,
            releasedAt = releasedAt,
        )
        releaseRequestAppender.append(releaseRequest)
        return RequestedRelease(releaseRequest, created = true)
    }
}
