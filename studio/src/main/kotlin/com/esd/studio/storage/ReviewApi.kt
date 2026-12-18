package com.esd.studio.storage

import java.time.Instant

// Data Access 레이어. review 서비스에 심사 요청을 넘긴다. DB가 아니지만 "밖의 자원에 닿는 곳"이라 리포지토리와 같은 레이어다.
// 다른 서비스를 호출하는 곳이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 HttpReviewApi다.
interface ReviewApi {
    // 심사 요청을 review에 넘긴다. review가 받아 저장했다고 답(2xx)하면 돌아오고, 그 밖에는 모두 ReviewCallFailedException이다.
    // review는 같은 id를 다시 받아도 한 번만 저장하므로, 답을 못 받아 다시 보내도 된다.
    fun sendReviewRequest(reviewRequestId: String, requestedAt: Instant, snapshotJson: String)
}

// review를 부르는 데 실패했다. 닿지 못함, 시간 초과, 거절을 구분하지 않는다.
class ReviewCallFailedException(cause: Throwable) : RuntimeException("REVIEW_CALL_FAILED", cause)
