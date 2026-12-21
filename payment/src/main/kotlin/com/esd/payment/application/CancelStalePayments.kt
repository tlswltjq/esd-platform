package com.esd.payment.application

import com.esd.payment.domain.StalePaymentSweeper
import org.springframework.stereotype.Service

// Business 레이어. 오래 PROCESSING으로 남은 결제를 취소하는 한 회차다.
// 한 건씩 따로 커밋한다. 그래서 execute에는 @Transactional을 붙이지 않고, 트랜잭션은 한 건을 맡은 StalePaymentCanceler가 연다.
@Service
class CancelStalePayments(
    private val stalePaymentSweeper: StalePaymentSweeper,
) {
    // 취소한 건수를 돌려준다. 한 회차에 몇 건까지 하는지는 StalePaymentSweeper가 정한다.
    fun execute(): Int = stalePaymentSweeper.sweep()
}
