package com.esd.studio.application

import com.esd.studio.domain.ReleaseRequestCloser
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. catalog가 거절한 출시 요청을 FAILED로 끝낸다(fail = 실패로 끝내다).
// FAILED는 그 버전을 막지 않아서, 창작자는 같은 버전으로 다시 출시를 요청할 수 있다(새 id).
@Service
class FailReleaseRequest(
    private val releaseRequestCloser: ReleaseRequestCloser,
) {
    // 바꿨으면 true다. 출시 요청 id가 아닌 값, 없는 요청, 이미 끝난 요청이면 그대로 두고 false다.
    @Transactional
    fun execute(rawReleaseRequestId: String): Boolean = releaseRequestCloser.fail(rawReleaseRequestId)
}
