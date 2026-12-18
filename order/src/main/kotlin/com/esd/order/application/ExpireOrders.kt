package com.esd.order.application

import com.esd.order.domain.OrderExpirer
import java.time.Instant
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 만료 처리 한 회차다. 결제 가능 시간이 지난 PENDING 주문을 EXPIRED로 바꾼다.
@Service
class ExpireOrders(
    private val orderExpirer: OrderExpirer,
) {
    // update 한 문장이다. 수정 query라 트랜잭션이 있어야 실행된다.
    @Transactional
    fun execute(): Int = orderExpirer.expire(Instant.now())
}
