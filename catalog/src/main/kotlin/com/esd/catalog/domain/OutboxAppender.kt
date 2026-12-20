package com.esd.catalog.domain

import com.esd.outbox.OutboxStore
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 발행할 것을 outbox에 넣는다. 종류와 payload를 정하고, 저장은 outbox library(OutboxStore)가 한다.
// Business가 연 트랜잭션 안에서, 그 업무 변경과 함께 호출한다. 그래야 변경과 발행할 것이 함께 저장되거나 함께 사라진다.
// 그 트랜잭션이 commit되면 outbox library가 한 번 바로 발행해 본다. 남은 것은 relay가 발행한다.
// id와 이유는 접두어 + 16진수, enum 이름이라 따옴표나 역슬래시가 들어가지 않는다. 그래서 payload를 문자열로 만든다.
@Component
class OutboxAppender(
    private val outboxStore: OutboxStore,
) {
    // 출시를 상품에 반영했다. payload는 topic catalog.release-completed에 발행되는 본문이다.
    // releasedAt은 catalog가 출시를 저장한 시각이다. studio가 출시 요청에 그대로 기록한다.
    fun appendReleaseCompleted(releaseId: ReleaseId, releasedAt: Instant) {
        val payload = """{"releaseRequestId":"${releaseId.value}","releasedAt":"$releasedAt"}"""
        outboxStore.append(OutboxType.RELEASE_COMPLETED.name, releaseId.value, payload, releasedAt)
    }

    // 받을 수 없는 출시 요청의 거절. payload는 topic catalog.release-rejected에 발행되는 본문이다.
    fun appendReleaseRejected(releaseId: ReleaseId, reason: ReleaseRejection, rejectedAt: Instant) {
        val payload = """{"releaseRequestId":"${releaseId.value}","rejectedAt":"$rejectedAt","reason":"${reason.name}"}"""
        outboxStore.append(OutboxType.RELEASE_REJECTED.name, releaseId.value, payload, rejectedAt)
    }
}
