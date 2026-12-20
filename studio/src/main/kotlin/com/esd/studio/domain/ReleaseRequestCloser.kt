package com.esd.studio.domain

import com.esd.studio.storage.ReleaseRequestRepository
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Component

// Implement 레이어. 출시 요청을 끝낸다(Closer = 닫는 것). REQUESTED인 요청만 바꾼다. 바꿨으면 true다.
// 출시 요청 id가 아닌 값, 없는 요청, 이미 끝난 요청이면 그대로 두고 false다. 같은 결과가 두 번 와도 된다(at-least-once).
@Component
class ReleaseRequestCloser(
    private val releaseRequestRepository: ReleaseRequestRepository,
) {
    // catalog가 출시를 상품에 반영했다. releasedAt은 catalog가 정한 값이다.
    fun complete(rawReleaseRequestId: String, releasedAt: Instant): Boolean {
        val releaseRequest = requested(rawReleaseRequestId) ?: return false
        // DB(timestamptz)는 마이크로초까지 담는다.
        releaseRequestRepository.update(releaseRequest.copy(status = ReleaseStatus.COMPLETED, releasedAt = releasedAt.truncatedTo(ChronoUnit.MICROS)))
        return true
    }

    // catalog가 출시 요청을 거절했다. FAILED로 끝낸다.
    // FAILED는 그 버전을 막지 않아서, 창작자는 같은 버전으로 다시 출시를 요청할 수 있다(새 id).
    fun fail(rawReleaseRequestId: String): Boolean {
        val releaseRequest = requested(rawReleaseRequestId) ?: return false
        releaseRequestRepository.update(releaseRequest.copy(status = ReleaseStatus.FAILED))
        return true
    }

    // 아직 REQUESTED인 요청. 그 행을 잠그고 읽는다. 완료와 거절이 동시에 와도 하나만 적용된다.
    private fun requested(rawReleaseRequestId: String): ReleaseRequest? {
        val releaseRequestId = ReleaseRequestId.parse(rawReleaseRequestId) ?: return null
        return releaseRequestRepository.findForUpdate(releaseRequestId)?.takeIf { it.status == ReleaseStatus.REQUESTED }
    }
}
