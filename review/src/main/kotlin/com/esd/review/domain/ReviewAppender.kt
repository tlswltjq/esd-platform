package com.esd.review.domain

import com.esd.review.storage.ReviewRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

// Implement 레이어. 심사 저장을 맡는다. 스냅샷은 JSON으로 굳혀 함께 저장한다.
@Component
class ReviewAppender(
    private val reviewRepository: ReviewRepository,
    private val jsonMapper: JsonMapper,
) {
    // 그 id의 심사가 없을 때만 저장한다. 저장했으면 true, 이미 있어서 두었으면 false다.
    // "있는지 보고 없으면 넣는다"를 DB의 한 문장으로 해서, 같은 요청이 동시에 와도 하나만 들어간다.
    fun appendIfAbsent(reviewId: ReviewId, requestedAt: Instant, snapshot: ReviewSnapshot): Boolean {
        val inserted = reviewRepository.insertIfAbsent(
            id = reviewId.value,
            projectId = snapshot.projectId,
            productCode = snapshot.productCode,
            ownerId = snapshot.ownerId,
            contentVersion = snapshot.contentVersion,
            title = snapshot.title,
            snapshot = jsonMapper.writeValueAsString(snapshot),
            status = ReviewStatus.REQUESTED.name,
            // DB(timestamptz)는 마이크로초까지 담는다.
            requestedAt = requestedAt.truncatedTo(ChronoUnit.MICROS),
            receivedAt = Instant.now().truncatedTo(ChronoUnit.MICROS),
        )
        return inserted == 1
    }
}
