package com.esd.catalog.domain

import com.esd.catalog.storage.ProductReleaseRepository
import java.time.Clock
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

// Implement 레이어. 받을 수 없는 출시 요청을 거절한다(Rejector = 거절하는 것). 거절할 수 있는지 보고 outbox에 넣는다.
@Component
class ReleaseRejector(
    private val productReleaseRepository: ProductReleaseRepository,
    private val outboxAppender: OutboxAppender,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 거절을 outbox에 넣었으면 true다. 어느 쪽이든 error 로그를 남긴다. 본문은 남기지 않는다.
    //   출시 요청 id가 없거나 id가 아닌 값 -> 알릴 대상을 알 수 없다. 넣지 않는다.
    //   이미 출시 이력으로 저장된 요청     -> 넣지 않는다. 처음 받은 것이 유효하다. 상품에는 반영됐는데 studio에서 FAILED가 되면 안 된다.
    // 거절한 요청이 다시 오면 거절도 다시 발행된다. studio는 이미 FAILED인 출시 요청을 그대로 둔다.
    fun reject(rawReleaseRequestId: String?, reason: ReleaseRejection): Boolean {
        val releaseId = ReleaseId.parse(rawReleaseRequestId)
        if (releaseId == null) {
            log.error("받을 수 없는 출시 요청을 넘긴다. 출시 요청 id를 읽을 수 없어 거절을 알릴 대상이 없다")
            return false
        }
        if (productReleaseRepository.exists(releaseId)) {
            log.error("받을 수 없는 출시 요청을 넘긴다. 이미 출시 이력으로 저장된 요청이라 거절하지 않는다. release={}", releaseId.value)
            return false
        }
        outboxAppender.appendReleaseRejected(releaseId, reason, Instant.now(clock))
        log.error("출시 요청을 거절한다. release={} reason={}", releaseId.value, reason)
        return true
    }

    // 이력을 넣고 보니 다른 프로젝트가 쓰는 상품 코드인 출시를 거절한다(taken = 이미 쓰이는).
    // 방금 넣은 이력을 지우고 거절을 넣는다. 같은 트랜잭션 안이라 그 이력은 밖에서 보인 적이 없다.
    fun rejectProductCodeTaken(releaseId: ReleaseId): Boolean {
        productReleaseRepository.delete(releaseId)
        return reject(releaseId.value, ReleaseRejection.PRODUCT_CODE_TAKEN)
    }
}
