package com.esd.studio.application

import com.esd.outbox.Delivery
import com.esd.outbox.OutboxDeliverer
import com.esd.studio.domain.AccountId
import com.esd.studio.domain.NotApprovedException
import com.esd.studio.domain.OutboxAppender
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.ReleaseRequest
import com.esd.studio.domain.ReleaseRequestAppender
import com.esd.studio.domain.ReleaseRequestId
import com.esd.studio.domain.ReleaseRequestReader
import com.esd.studio.domain.ReleaseStatus
import com.esd.studio.domain.RequestedRelease
import com.esd.studio.domain.ReviewRequestReader
import com.esd.studio.domain.StaleContentVersionException
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

// Business 레이어. 승인된 지금 버전의 출시를 요청한다. 요청은 outbox에 넣어 catalog에 전달한다.
@Service
class RequestRelease(
    private val projectReader: ProjectReader,
    private val releaseRequestReader: ReleaseRequestReader,
    private val reviewRequestReader: ReviewRequestReader,
    private val releaseRequestAppender: ReleaseRequestAppender,
    private val outboxAppender: OutboxAppender,
    private val outboxDeliverer: OutboxDeliverer,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 1. 트랜잭션 하나에서 프로젝트를 잠그고 "기존 출시 요청 확인, 새 요청을 REQUESTED로 저장, outbox에 넣기"를 한다.
    //    동시 요청에도 버전마다 하나만 생긴다. 이 트랜잭션 안에서는 catalog를 호출하지 않는다.
    // 2. 아직 REQUESTED면 커밋한 뒤 그 프로젝트의 outbox에 남은 것을 바로 전달해 본다.
    //    전달되면 같은 트랜잭션에서 출시 요청이 COMPLETED가 되고 releasedAt이 적힌다(OutboxResultListener).
    //    catalog가 4xx로 거절하면 FAILED가 된다. 전달하지 못하면 REQUESTED로 남고 relay가 다시 전달한다.
    //
    // 응답은 전달 결과를 싣지 않는다. 1번에서 저장하거나 읽은 그대로 답하므로 새 요청은 항상 REQUESTED다.
    // 창작자는 출시 요청 조회(GetReleaseRequest)로 결과를 확인한다.
    //
    // 멱등하다. 이 버전에 REQUESTED나 COMPLETED인 출시 요청이 있으면 새로 만들지 않고 그것을 돌려준다.
    // FAILED만 있으면 새 출시 요청(새 id)을 만든다. catalog가 거절한 버전을 같은 버전으로 다시 출시할 수 있다.
    fun execute(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedRelease {
        val requested = transactionTemplate.execute { request(creatorId, rawProjectId, contentVersion) }
        val releaseRequest = requested.releaseRequest
        // 이미 COMPLETED인 요청을 돌려주는 경우다. 전달할 것이 없다.
        if (releaseRequest.status != ReleaseStatus.REQUESTED) {
            return requested
        }
        deliverNow(releaseRequest.projectId.value)
        return requested
    }

    private fun request(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedRelease {
        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }

        val existing = releaseRequestReader.findActive(project.id, project.contentVersion)
        if (existing != null) {
            return RequestedRelease(existing, created = false)
        }

        val approved = reviewRequestReader.findApproved(project.id, project.contentVersion) ?: throw NotApprovedException()

        val releaseRequest = ReleaseRequest(
            id = ReleaseRequestId.generate(),
            projectId = project.id,
            reviewRequestId = approved.reviewRequestId,
            contentVersion = project.contentVersion,
            status = ReleaseStatus.REQUESTED,
            // DB(timestamptz)는 마이크로초까지 담는다.
            createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS),
            releasedAt = null,
        )
        releaseRequestAppender.append(releaseRequest)
        outboxAppender.appendReleaseRequest(releaseRequest, approved.snapshotJson, releaseRequest.createdAt)
        return RequestedRelease(releaseRequest, created = true)
    }

    // 그 프로젝트의 outbox에 남은 것을 넣은 순서대로 지금 전달해 본다. 한 건마다 트랜잭션 하나다.
    // 전달하지 못하면 그만둔다. 예외를 내지 않는다.
    private fun deliverNow(projectId: String) {
        try {
            // 한 프로젝트에 남은 것은 보통 하나다. 열 건까지만 한다.
            repeat(10) {
                val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
                val delivery = transactionTemplate.execute { outboxDeliverer.deliverNextOf(projectId, now) }
                if (delivery == Delivery.NOTHING || delivery == Delivery.POSTPONED) {
                    return
                }
            }
        } catch (e: RuntimeException) {
            // 전달 결과를 적지 못했다(DB 오류 등). relay가 다시 전달한다.
            log.warn("출시 요청의 즉시 전달에 실패했다. {}", e.javaClass.simpleName)
        }
    }
}
