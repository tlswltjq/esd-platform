package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.ContentVersionChecker
import com.esd.studio.domain.OutboxAppender
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.ReleaseRequestAppender
import com.esd.studio.domain.ReleaseRequestChecker
import com.esd.studio.domain.RequestedRelease
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 승인된 지금 버전의 출시를 요청한다. 요청은 outbox에 넣어 Kafka에 발행하고, catalog가 읽는다.
@Service
class RequestRelease(
    private val projectReader: ProjectReader,
    private val contentVersionChecker: ContentVersionChecker,
    private val releaseRequestChecker: ReleaseRequestChecker,
    private val releaseRequestAppender: ReleaseRequestAppender,
    private val outboxAppender: OutboxAppender,
) {
    // 트랜잭션 하나에서 프로젝트를 잠그고 "같은 요청 확인, 새 요청을 REQUESTED로 저장, outbox에 넣기"를 한다.
    // 동시 요청에도 버전마다 하나만 생긴다. 이 트랜잭션 안에서는 발행하지 않는다.
    // 발행은 commit 뒤 outbox library가 한 번 바로 해 보고, 남으면 relay가 한다.
    // catalog의 결과는 이벤트로 되돌아온다. 완료면 COMPLETED가 되고 releasedAt이 적힌다(CompleteReleaseRequest).
    // 거절이면 FAILED가 된다(FailReleaseRequest).
    //
    // 응답은 출시 결과를 싣지 않는다. 새 요청은 항상 REQUESTED다. 창작자는 출시 요청 조회(GetReleaseRequest)로 결과를 확인한다.
    // 멱등하다. 이 버전에 REQUESTED나 COMPLETED인 출시 요청이 있으면 새로 만들지 않고 그것을 돌려준다.
    // FAILED만 있으면 새 출시 요청(새 id)을 만든다.
    @Transactional
    fun execute(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedRelease {
        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        contentVersionChecker.check(project, contentVersion)
        releaseRequestChecker.findSameRequest(project)?.let { return RequestedRelease(it, created = false) }

        val approved = releaseRequestChecker.getApprovedReview(project)
        val releaseRequest = releaseRequestAppender.append(project, approved)
        outboxAppender.appendReleaseRequest(releaseRequest, approved.snapshotJson)
        return RequestedRelease(releaseRequest, created = true)
    }
}
