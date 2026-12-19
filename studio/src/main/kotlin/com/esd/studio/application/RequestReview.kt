package com.esd.studio.application

import com.esd.outbox.Delivery
import com.esd.outbox.OutboxDeliverer
import com.esd.studio.domain.AccountId
import com.esd.studio.domain.BuildReader
import com.esd.studio.domain.NotReadyForReviewException
import com.esd.studio.domain.OutboxAppender
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.RequestedReview
import com.esd.studio.domain.ReviewInProgressException
import com.esd.studio.domain.ReviewRequestAppender
import com.esd.studio.domain.ReviewRequestReader
import com.esd.studio.domain.StaleContentVersionException
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

// Business 레이어. 지금 내용으로 심사를 요청한다. 요청 시점의 내용은 스냅샷으로 굳는다.
// 새 요청은 outbox에 넣어 review 서비스에 전달한다.
@Service
class RequestReview(
    private val projectReader: ProjectReader,
    private val reviewRequestReader: ReviewRequestReader,
    private val buildReader: BuildReader,
    private val reviewRequestAppender: ReviewRequestAppender,
    private val outboxAppender: OutboxAppender,
    private val outboxDeliverer: OutboxDeliverer,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 1. 트랜잭션 하나에서 프로젝트를 잠그고 "진행 중인 요청 확인, 새 요청 저장, outbox에 넣기"를 한다.
    //    동시에 두 번 눌러도 요청은 하나만 생긴다. 요청과 outbox의 행은 함께 저장되거나 함께 사라진다.
    //    이 트랜잭션 안에서는 review를 호출하지 않는다. 프로젝트 행의 잠금을 쥔 채 review의 답을 기다리지 않는다.
    // 2. 커밋한 뒤 그 프로젝트의 outbox에 남은 것을 바로 전달해 본다. 실패해도 요청은 저장됐고 응답은 성공이다.
    //    남은 것은 relay가 전달한다(outbox library의 OutboxRelay).
    //    review가 4xx로 거절하면 같은 트랜잭션에서 심사 요청이 FAILED가 된다(ReviewRequestUpdater).
    // 3. 심사 요청을 다시 읽어 지금 상태로 답한다.
    //
    // 같은 내용으로 이미 요청했으면 새로 만들지 않고 그 요청을 돌려준다. outbox에 더 넣지 않는다.
    // 이때도 2번은 한다. 앞의 전달이 실패해 남아 있으면 다시 요청하는 것으로 바로 전달된다.
    fun execute(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedReview {
        val requested = transactionTemplate.execute { request(creatorId, rawProjectId, contentVersion) }
        deliverNow(requested.reviewRequest.projectId.value)
        return RequestedReview(reviewRequestReader.get(requested.reviewRequest.id), requested.created)
    }

    private fun request(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedReview {
        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }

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
        outboxAppender.appendReviewRequest(appended.reviewRequest, appended.snapshotJson, appended.reviewRequest.createdAt)
        return RequestedReview(appended.reviewRequest, created = true)
    }

    // 그 프로젝트의 outbox에 남은 것을 넣은 순서대로 지금 전달해 본다. 한 건마다 트랜잭션 하나다.
    // 전달하지 못하면 그만둔다. 예외를 내지 않는다.
    private fun deliverNow(projectId: String) {
        try {
            // 한 프로젝트에 남은 것은 보통 하나다. 열 건까지만 한다.
            repeat(10) {
                // DB(timestamptz)는 마이크로초까지 담는다.
                val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
                val delivery = transactionTemplate.execute { outboxDeliverer.deliverNextOf(projectId, now) }
                if (delivery == Delivery.NOTHING || delivery == Delivery.POSTPONED) {
                    return
                }
            }
        } catch (e: RuntimeException) {
            // 전달 결과를 적지 못했다(DB 오류 등). relay가 다시 전달한다.
            log.warn("심사 요청의 즉시 전달에 실패했다. {}", e.javaClass.simpleName)
        }
    }
}
