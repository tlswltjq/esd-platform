package com.esd.catalog.application

import com.esd.catalog.domain.OutboxAppender
import com.esd.catalog.domain.ReleaseAppender
import com.esd.catalog.domain.ReleaseApplier
import com.esd.catalog.domain.ReleaseReader
import com.esd.catalog.domain.ReleaseRejection
import com.esd.catalog.domain.ReleaseRejector
import com.esd.catalog.domain.ReleaseSnapshot
import com.esd.catalog.domain.ReleaseValidator
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. studio가 발행한 출시 요청을 받아 상품에 반영하고 출시 이력을 남긴 뒤, 결과를 이벤트로 알린다.
@Service
class ReceiveRelease(
    private val releaseValidator: ReleaseValidator,
    private val releaseReader: ReleaseReader,
    private val releaseApplier: ReleaseApplier,
    private val releaseAppender: ReleaseAppender,
    private val releaseRejector: ReleaseRejector,
    private val outboxAppender: OutboxAppender,
    private val clock: Clock,
) {
    // 받을 수 있는 요청 -> 상품에 반영하고 출시 이력을 저장한 뒤 완료를 outbox에 넣는다.
    // 받을 수 없는 요청 -> 거절을 outbox에 넣는다. 값이 틀렸거나, 다른 프로젝트가 쓰는 상품 코드다.
    // 상품, 출시 이력, outbox는 한 트랜잭션이라 함께 저장되거나 함께 사라진다.
    // 멱등하다. 이미 출시 이력이 있는 출시 요청 id를 다시 받으면 상품을 건드리지 않고 완료도 다시 넣지 않는다(Kafka의 재전달).
    @Transactional
    fun execute(rawReleaseRequestId: String?, snapshot: ReleaseSnapshot?) {
        val request = releaseValidator.validate(rawReleaseRequestId, snapshot)
        if (request == null) {
            releaseRejector.reject(rawReleaseRequestId, ReleaseRejection.INVALID_RELEASE)
            return
        }
        if (releaseReader.exists(request.releaseId)) {
            return
        }

        val releasedAt = Instant.now(clock)
        if (!releaseApplier.apply(request.snapshot, releasedAt)) {
            releaseRejector.reject(rawReleaseRequestId, ReleaseRejection.PRODUCT_CODE_TAKEN)
            return
        }
        if (releaseAppender.appendIfAbsent(request.releaseId, request.snapshot, releasedAt)) {
            outboxAppender.appendReleaseCompleted(request.releaseId, releasedAt)
        }
    }
}
