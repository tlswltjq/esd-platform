package com.esd.review.domain

// Implement 레이어의 port. 방금 남긴 판정을 studio에 알린다.
// 다른 서비스 호출이라 인터페이스로 분리한다(README "코드 규칙"). 구현은 Data Access의 HttpReviewResultSender다.
interface ReviewResultSender {
    // 판정이 있는 심사만 알린다. studio가 받지 못하면 StudioUnavailableException을 던진다.
    // studio는 같은 결과를 다시 받아도 한 번만 반영하므로, 응답을 못 받아 다시 보내도 된다.
    fun send(review: Review)
}
