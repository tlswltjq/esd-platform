package com.esd.payment.domain

import com.esd.payment.storage.PaymentRepository
import java.time.Instant
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

// Implement 레이어. 결제 행 하나를 만들어 커밋한다(appender = 덧붙이는 것).
// 저장만 하는데도 따로 둔 까닭은 트랜잭션의 경계다. 이 트랜잭션은 insert 하나뿐이어야 한다.
// 겹쳐서 예외가 나면 그 트랜잭션은 되돌려지므로, 받는 쪽(PaymentStarter)은 이 트랜잭션 밖에서 받아야 일을 이어 갈 수 있다.
@Component
class PaymentAppender(
    private val paymentRepository: PaymentRepository,
) {
    // PROCESSING 결제를 만든다. 돌아오면 커밋돼 있다.
    // 그 계정이 그 주문에 만든 취소되지 않은 결제가 이미 있으면 ActivePaymentExistsException이다.
    @Transactional
    fun append(id: PaymentId, orderId: OrderId, accountId: AccountId, method: PaymentMethod, now: Instant) {
        paymentRepository.insert(id, orderId, accountId, method, now)
    }
}
