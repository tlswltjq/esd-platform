package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.ContentVersionChecker
import com.esd.studio.domain.OutboxAppender
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.RequestedReview
import com.esd.studio.domain.ReviewRequestAppender
import com.esd.studio.domain.ReviewRequestChecker
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 지금 내용으로 심사를 요청한다. 요청 시점의 내용은 스냅샷으로 굳는다.
// 새 요청은 outbox에 넣어 review 서비스에 전달한다.
@Service
class RequestReview(
    private val projectReader: ProjectReader,
    private val contentVersionChecker: ContentVersionChecker,
    private val reviewRequestChecker: ReviewRequestChecker,
    private val reviewRequestAppender: ReviewRequestAppender,
    private val outboxAppender: OutboxAppender,
) {
    // 트랜잭션 하나에서 프로젝트를 잠그고 "같은 요청 확인, 새 요청 저장, outbox에 넣기"를 한다.
    // 동시에 두 번 눌러도 요청은 하나만 생긴다. 요청과 outbox의 행은 함께 저장되거나 함께 사라진다.
    // 이 트랜잭션 안에서는 발행하지 않는다. 발행은 commit 뒤 outbox library가 한 번 바로 해 보고, 남으면 relay가 한다.
    // review가 받을 수 없다고 거절하면 거절 이벤트가 오고 심사 요청이 FAILED가 된다(FailReviewRequest).
    //
    // 응답은 전달 결과를 싣지 않는다. 항상 REQUESTED다. 창작자는 프로젝트 조회로 심사 요청의 상태를 확인한다.
    // 같은 내용으로 이미 요청했으면 새로 만들지 않고 그 요청을 돌려준다. outbox에 더 넣지 않는다.
    @Transactional
    fun execute(creatorId: AccountId, rawProjectId: String, contentVersion: Long): RequestedReview {
        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        contentVersionChecker.check(project, contentVersion)
        reviewRequestChecker.findSameRequest(project)?.let { return RequestedReview(it, created = false) }

        val build = reviewRequestChecker.getReviewableBuild(project)
        val appended = reviewRequestAppender.append(project, build)
        outboxAppender.appendReviewRequest(appended.reviewRequest, appended.snapshotJson)
        return RequestedReview(appended.reviewRequest, created = true)
    }
}
