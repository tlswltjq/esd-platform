package com.esd.catalog.application

import com.esd.catalog.domain.CurrentTime
import com.esd.catalog.domain.ReleaseApplier
import com.esd.catalog.domain.ReceivedRelease
import com.esd.catalog.domain.ReleaseAppender
import com.esd.catalog.domain.ReleaseReader
import com.esd.catalog.domain.ReleaseSnapshot
import com.esd.catalog.domain.ReleaseValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. studio의 출시 요청을 받아 출시 이력을 남기고 상품에 반영한다.
@Service
class ReceiveRelease(
    private val releaseValidator: ReleaseValidator,
    private val releaseAppender: ReleaseAppender,
    private val releaseApplier: ReleaseApplier,
    private val releaseReader: ReleaseReader,
    private val currentTime: CurrentTime,
) {
    // 멱등하다. 같은 출시 요청 id를 다시 받으면 상품을 건드리지 않고 처음 결과를 답한다(studio의 재시도).
    // 상품 반영이 실패하면 출시 이력도 함께 롤백된다.
    @Transactional
    fun execute(rawReleaseRequestId: String, snapshot: ReleaseSnapshot): ReceivedRelease {
        val releaseId = releaseValidator.validate(rawReleaseRequestId, snapshot)
        val releasedAt = currentTime.now()

        val created = releaseAppender.appendIfAbsent(releaseId, snapshot, releasedAt)
        if (created) {
            releaseApplier.apply(snapshot, releasedAt)
        }

        return ReceivedRelease(releaseReader.get(releaseId), created)
    }
}
