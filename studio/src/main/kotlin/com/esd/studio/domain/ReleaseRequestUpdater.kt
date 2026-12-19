package com.esd.studio.domain

import com.esd.outbox.OutboxListener
import com.esd.outbox.OutboxMessage
import com.esd.studio.storage.ReleaseRequestRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 출시 요청의 상태를 전달 결과에 맞게 바꾼다.
// outbox library의 OutboxListener를 구현한다. outbox 행에 결과를 적는 것과 같은 트랜잭션 안에서 호출된다.
// 그래서 "catalog에는 전달됐는데 출시 요청은 REQUESTED"인 채로 커밋되지 않는다.
@Component
class ReleaseRequestUpdater(
    private val releaseRequestRepository: ReleaseRequestRepository,
) : OutboxListener {
    // catalog가 출시를 저장했다. reply는 catalog가 정한 releasedAt이다(HttpOutboxSender가 돌려준다).
    override fun delivered(message: OutboxMessage, reply: String?) {
        if (message.type != OutboxType.RELEASE_REQUEST.name) {
            return
        }
        val releasedAt = reply?.let { Instant.parse(it) } ?: throw IllegalStateException("releasedAt이 없다")
        val entity = releaseRequestRepository.findById(releaseRequestIdOf(message.payload).value)
            .orElseThrow { IllegalStateException("출시 요청이 없다") }
        // 같은 건이 두 번 전달돼도 처음 결과를 그대로 둔다.
        if (entity.status == ReleaseStatus.REQUESTED.name) {
            entity.status = ReleaseStatus.COMPLETED.name
            entity.releasedAt = releasedAt
        }
    }

    // catalog가 4xx로 거절했다. 다시 전달하지 않으므로 출시 요청을 FAILED로 끝낸다.
    override fun rejected(message: OutboxMessage, status: Int) {
        if (message.type != OutboxType.RELEASE_REQUEST.name) {
            return
        }
        val entity = releaseRequestRepository.findById(releaseRequestIdOf(message.payload).value)
            .orElseThrow { IllegalStateException("출시 요청이 없다") }
        if (entity.status == ReleaseStatus.REQUESTED.name) {
            entity.status = ReleaseStatus.FAILED.name
        }
    }
}
