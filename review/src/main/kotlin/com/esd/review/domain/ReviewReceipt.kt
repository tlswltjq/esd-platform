package com.esd.review.domain

// 심사 요청 id마다 처음 내린 결론(receipt = 접수 기록). 한 번 정해지면 바뀌지 않는다.
enum class ReceiptOutcome {
    // 받아서 심사로 저장했다.
    ACCEPTED,

    // 받을 수 없어 거절했다.
    REJECTED,
}
