package com.esd.order.domain

import com.esd.order.storage.OrderRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 결제 가능 시간이 지난 주문의 만료를 맡는다.
@Component
class OrderExpirer(
    private val orderRepository: OrderRepository,
    private val clock: Clock,
) {
    // 만료 시각이 now 이전인 PENDING 주문을 EXPIRED로 바꾸고, 바꾼 수를 돌려준다.
    // 결제 중(PAYMENT_PROCESSING)인 주문은 건드리지 않는다. 결제가 취소돼 PENDING으로 돌아오면 다음 회차에 만료된다.
    // 여러 행을 한 문장으로 바꾼다(조건부 update). admission이 잠근 주문은 그 트랜잭션이 끝난 뒤의 상태로 다시 보므로 둘 중 하나만 통과한다.
    fun expire(): Int = orderRepository.expirePending(Instant.now(clock))
}
