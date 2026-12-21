package com.esd.payment.application

import com.esd.payment.domain.StalePaymentCanceler
import org.springframework.stereotype.Service

// Business 레이어. 오래 PROCESSING으로 남은 결제를 취소하는 한 회차다.
// 한 건씩 따로 커밋한다. 그래서 execute에는 @Transactional을 붙이지 않고, 트랜잭션은 StalePaymentCanceler가 연다.
@Service
class CancelStalePayments(
    private val stalePaymentCanceler: StalePaymentCanceler,
) {
    // 취소한 건수를 돌려준다. 한 회차에 100건까지 한다. 남은 것은 다음 회차가 한다.
    fun execute(): Int {
        var canceled = 0
        while (canceled < 100 && stalePaymentCanceler.cancelNext()) {
            canceled++
        }
        return canceled
    }
}
