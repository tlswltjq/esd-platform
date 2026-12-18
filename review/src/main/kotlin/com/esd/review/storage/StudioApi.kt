package com.esd.review.storage

import java.time.Instant

// Data Access 레이어. studio 서비스에 심사 결과를 알린다. DB가 아니지만 "밖의 자원에 닿는 곳"이라 리포지토리와 같은 레이어다.
// 다른 서비스를 호출하는 곳이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 HttpStudioApi다.
interface StudioApi {
    // 심사 결과를 studio에 알린다. studio가 받아 적었다고 답(2xx)하면 돌아오고, 그 밖에는 모두 StudioCallFailedException이다.
    // studio는 같은 결과를 다시 받아도 한 번만 적으므로, 답을 못 받아 다시 보내도 된다.
    fun sendReviewResult(reviewRequestId: String, status: String, decidedAt: Instant, rejectionReason: String?)
}

// studio를 부르는 데 실패했다. 닿지 못함, 시간 초과, 거절을 구분하지 않는다.
class StudioCallFailedException(cause: Throwable) : RuntimeException("STUDIO_CALL_FAILED", cause)
