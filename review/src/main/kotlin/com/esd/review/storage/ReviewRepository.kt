package com.esd.review.storage

import com.esd.review.domain.Decision
import com.esd.review.domain.PageQuery
import com.esd.review.domain.Review
import com.esd.review.domain.ReviewDetail
import com.esd.review.domain.ReviewId
import com.esd.review.domain.ReviewPage
import com.esd.review.domain.ReviewSnapshot
import com.esd.review.domain.ReviewStatus
import java.time.Instant
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Repository
import tools.jackson.databind.json.JsonMapper

// Data Access 레이어. 심사의 저장소다(store = 저장소). table review를 읽고 쓴다.
// domain 값을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
// 스냅샷은 JSON 문자열로 저장한다. 그 변환도 여기서 한다.
@Repository
class ReviewRepository(
    private val reviewJpaRepository: ReviewJpaRepository,
    private val jsonMapper: JsonMapper,
) {
    // 심사 하나. 스냅샷은 읽어 풀지 않는다. 없으면 null이다.
    fun find(reviewId: ReviewId): Review? = reviewJpaRepository.findById(reviewId.value).orElse(null)?.toReview()

    // 심사 하나를 스냅샷과 함께 읽는다. 없으면 null이다.
    fun findDetail(reviewId: ReviewId): ReviewDetail? = reviewJpaRepository.findById(reviewId.value).orElse(null)?.let {
        ReviewDetail(it.toReview(), jsonMapper.readValue(it.snapshot, ReviewSnapshot::class.java))
    }

    // 그 상태의 심사를 먼저 요청한 것부터 한 쪽 읽는다. 요청 시각이 같으면 id 순이라 쪽 사이에 순서가 흔들리지 않는다.
    // 스냅샷은 읽지 않는다. 본문이 커서 목록마다 싣기에는 무겁다. 판정도 읽지 않는다.
    fun findPage(status: ReviewStatus, query: PageQuery): ReviewPage {
        val sort = Sort.by(Sort.Order.asc("requestedAt"), Sort.Order.asc("reviewId"))
        val page = reviewJpaRepository.findByStatus(status.name, PageRequest.of(query.page, query.size, sort))
        return ReviewPage(
            items = page.content.map { it.toReview() },
            page = query.page,
            size = query.size,
            total = page.totalElements,
        )
    }

    // 새 심사를 REQUESTED로 저장한다. 그 id를 접수 기록(review_receipt)에 먼저 넣은 처리만 부른다(ReviewAppender).
    // 그래서 같은 id의 심사는 이미 있을 수 없고, 있는지 보지 않는다.
    fun append(reviewId: ReviewId, snapshot: ReviewSnapshot, requestedAt: Instant, receivedAt: Instant) {
        reviewJpaRepository.save(
            ReviewEntity(
                reviewId = reviewId.value,
                projectId = snapshot.projectId,
                productCode = snapshot.productCode,
                ownerId = snapshot.ownerId,
                contentVersion = snapshot.contentVersion,
                title = snapshot.title,
                snapshot = jsonMapper.writeValueAsString(snapshot),
                status = ReviewStatus.REQUESTED.name,
                requestedAt = requestedAt,
                receivedAt = receivedAt,
                decidedBy = null,
                decidedAt = null,
                rejectionReason = null,
            ),
        )
    }

    // 아직 판정하지 않은(REQUESTED) 심사에만 판정을 적는다. 적었으면 true다.
    // "판정 전인지 보고 적는다"를 DB의 한 문장으로 해서, 두 심사자가 동시에 판정해도 먼저 닿은 하나만 적힌다.
    fun decideIfRequested(reviewId: ReviewId, status: ReviewStatus, decision: Decision): Boolean = reviewJpaRepository.decideIfRequested(
        id = reviewId.value,
        status = status.name,
        decidedBy = decision.decidedBy,
        decidedAt = decision.decidedAt,
        rejectionReason = decision.rejectionReason,
    ) == 1

    private fun ReviewEntity.toReview(): Review = Review(
        id = ReviewId(reviewId),
        projectId = projectId,
        contentVersion = contentVersion,
        productCode = productCode,
        title = title,
        status = ReviewStatus.valueOf(status),
        requestedAt = requestedAt,
        receivedAt = receivedAt,
        decision = decision(decidedBy, decidedAt, rejectionReason),
    )

    private fun ReviewSummaryRow.toReview(): Review = Review(
        id = ReviewId(reviewId),
        projectId = projectId,
        contentVersion = contentVersion,
        productCode = productCode,
        title = title,
        status = ReviewStatus.valueOf(status),
        requestedAt = requestedAt,
        receivedAt = receivedAt,
    )

    // 판정 전에는 판정한 사람과 시각이 비어 있다(DB의 ck_review_decision이 함께 있거나 함께 없게 한다).
    private fun decision(decidedBy: String?, decidedAt: Instant?, rejectionReason: String?): Decision? =
        if (decidedBy != null && decidedAt != null) Decision(decidedBy, decidedAt, rejectionReason) else null
}
