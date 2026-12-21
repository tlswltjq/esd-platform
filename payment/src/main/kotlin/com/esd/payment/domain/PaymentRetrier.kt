package com.esd.payment.domain

import org.springframework.stereotype.Component

// Implement 레이어. 엇갈린 결제 시도를 처음부터 다시 한다(retrier = 다시 시도하는 것).
// 결제를 만들고 처리하는 사이에 다른 요청이나 오래된 결제의 자동 취소(StalePaymentCanceler)가 그 결제를 취소할 수 있다.
// 그때는 오류로 끝내지 않고 새 결제로 다시 한다. 몇 번까지 할지와 끝내 안 됐을 때의 답을 여기서 정한다.
// 트랜잭션을 열지 않는다. 시도 한 번 안의 단계들이 각자 커밋한다(PaymentStarter, PaymentProcessor).
@Component
class PaymentRetrier {
    // attempt는 결제 시도 한 번이다. 결과가 나오면 그것을 돌려주고, 엇갈렸으면(null) 다시 한다. 세 번까지 한다.
    // attempt가 던진 예외(잔액 부족, order의 거절)는 그대로 나간다. 다시 하지 않는다.
    fun retryWhileCanceled(attempt: () -> PayResult?): PayResult {
        repeat(MAX_ATTEMPTS) {
            attempt()?.let { return it }
        }
        // 같은 주문의 요청이 계속 엇갈렸다. 다시 요청하면 된다.
        throw OrderUnavailableException(null)
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
