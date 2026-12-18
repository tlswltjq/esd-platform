package com.esd.studio.domain

// Implement 레이어의 port. 저장한 심사 요청을 review 서비스에 넘긴다.
// 다른 서비스 호출이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 Data Access의 HttpReviewRequestSender다.
interface ReviewRequestSender {
    // review가 받아 저장했다고 응답(2xx)하면 돌아온다. review가 받지 못하면 ReviewUnavailableException을 던진다.
    // review는 같은 id를 다시 받아도 한 번만 저장하므로, 응답을 못 받아 다시 보내도 된다.
    fun send(reviewRequest: ReviewRequest, snapshotJson: String)
}
