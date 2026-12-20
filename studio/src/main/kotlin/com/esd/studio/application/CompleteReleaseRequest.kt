package com.esd.studio.application

import com.esd.studio.domain.ReleaseRequestCloser
import java.time.Instant
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. catalog가 상품에 반영한 출시 요청을 COMPLETED로 끝내고 출시 시각을 적는다(complete = 완료로 끝내다).
@Service
class CompleteReleaseRequest(
    private val releaseRequestCloser: ReleaseRequestCloser,
) {
    // 바꿨으면 true다. 출시 요청 id가 아닌 값, 없는 요청, 이미 끝난 요청이면 그대로 두고 false다.
    // releasedAt은 catalog가 출시를 저장한 시각이다.
    @Transactional
    fun execute(rawReleaseRequestId: String, releasedAt: Instant): Boolean = releaseRequestCloser.complete(rawReleaseRequestId, releasedAt)
}
