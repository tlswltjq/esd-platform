package com.esd.review.storage

import com.esd.review.domain.ReceiptOutcome
import com.esd.review.domain.ReviewId
import java.time.Instant
import org.springframework.stereotype.Repository

// Data Access 레이어. 심사 요청의 접수 기록 저장소다. table review_receipt를 읽고 쓴다.
@Repository
class ReviewReceiptRepository(
    private val reviewReceiptJpaRepository: ReviewReceiptJpaRepository,
) {
    // 그 id에 결론이 없을 때만 이 결론을 적는다. 적었으면 true, 이미 결론이 있으면 false다.
    // "있는지 보고 없으면 넣는다"를 DB의 한 문장으로 해서, 같은 id의 요청이 동시에 와도 하나만 적는다.
    fun insertIfAbsent(reviewId: ReviewId, outcome: ReceiptOutcome, decidedAt: Instant): Boolean =
        reviewReceiptJpaRepository.insertIfAbsent(reviewId.value, outcome.name, decidedAt) == 1
}
