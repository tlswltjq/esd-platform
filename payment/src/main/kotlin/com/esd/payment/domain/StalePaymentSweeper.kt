package com.esd.payment.domain

import org.springframework.stereotype.Component

// Implement 레이어. 오래 PROCESSING으로 남은 결제를 한 회차만큼 취소한다(sweep = 쓸어 내다, 남은 것을 차례로 치운다).
// 한 건의 취소와 그 트랜잭션은 StalePaymentCanceler가 맡는다. 여기에는 반복과 한 회차의 상한만 있다.
// StalePaymentCanceler 안에서 반복하면 같은 class의 메서드 호출이라 한 건마다 트랜잭션이 열리지 않는다. 그래서 class를 나눴다.
@Component
class StalePaymentSweeper(
    private val stalePaymentCanceler: StalePaymentCanceler,
) {
    // 남은 것이 없거나 한 회차의 상한에 닿을 때까지 한 건씩 취소하고, 취소한 건수를 돌려준다. 남은 것은 다음 회차가 한다.
    // 한 건이 실패하면 예외가 그대로 나간다. 앞에서 취소한 것은 이미 커밋돼 남는다.
    fun sweep(): Int {
        var canceled = 0
        while (canceled < MAX_PER_ROUND && stalePaymentCanceler.cancelNext()) {
            canceled++
        }
        return canceled
    }

    private companion object {
        const val MAX_PER_ROUND = 100
    }
}
