package com.esd.payment.domain

import com.esd.payment.storage.PaymentRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 결제 생성을 맡는다.
@Component
class PaymentStarter(
    private val paymentRepository: PaymentRepository,
    private val paymentAppender: PaymentAppender,
    private val clock: Clock,
) {
    // 그 계정이 그 주문에 만든 취소되지 않은 결제를 돌려준다. 없으면 PROCESSING으로 만든다.
    // 같은 계정의 같은 주문 요청이 동시에 와도 하나만 생기고 모두 같은 결제를 받는다.
    // 트랜잭션을 열지 않는다. 결제 행은 PaymentAppender가 제 트랜잭션으로 만들어 커밋한다.
    // 돌아오면 결제 행이 커밋돼 있어서, 그 뒤에 order를 호출해도 order에만 있는 결제 id가 생기지 않는다.
    // 만들지 못했는데 읽을 때는 없으면 null이다. 먼저 있던 결제가 그 사이에 취소됐거나, deadlock의 상대가 아직 커밋하지 않은 것이다.
    // 다시 호출하면 된다(PaymentRetrier). 다시 만들 때는 상대의 커밋을 기다린 뒤라 그 결제를 읽는다.
    // 구매자가 맞는지는 여기서 모른다. order가 admission에서 확인한다. 그래서 결제는 계정마다 따로 생긴다.
    // 다른 계정이 남의 주문 id로 만든 결제는 admission에서 거절돼 취소되고, 실제 구매자의 결제를 막지 않는다(#463).
    fun startIfAbsent(orderId: OrderId, accountId: AccountId): Payment? {
        try {
            paymentAppender.append(PaymentId.generate(), orderId, accountId, PaymentMethod.WALLET, Instant.now(clock))
        } catch (e: ActivePaymentExistsException) {
            // 취소되지 않은 결제가 이미 있다. 아래에서 그것을 읽는다.
        } catch (e: ConcurrentPaymentStartException) {
            // 같은 주문의 다른 생성과 deadlock이 되어 이쪽이 되돌려졌다(#518). 상대는 결제를 만든다. 아래에서 그것을 읽는다.
            // 앞 결제의 취소가 커밋되기를 둘이 함께 기다리다가, 커밋 뒤 둘 다 유일 index의 공유 잠금을 얻고 서로를 기다린 경우다.
        }
        return paymentRepository.findActive(orderId, accountId)
    }
}
