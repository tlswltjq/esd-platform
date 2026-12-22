package com.esd.order.storage

import jakarta.persistence.LockModeType
import java.time.Instant
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface OrderJpaRepository : JpaRepository<OrderEntity, String> {
    fun findByBuyerIdAndRequestId(buyerId: String, requestId: String): OrderEntity?

    fun findByOrderIdAndBuyerId(orderId: String, buyerId: String): OrderEntity?

    fun findByBuyerId(buyerId: String, pageable: Pageable): Page<OrderEntity>

    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 주문의 다른 전환과 만료는 여기서 기다린다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderEntity o where o.orderId = :orderId")
    fun findForUpdate(@Param("orderId") orderId: String): OrderEntity?

    // 만료 시각이 지난 PENDING 주문을 모두 EXPIRED로 바꾼다. 바꾼 행의 수를 돌려준다.
    // 여러 행을 한 문장으로 바꾼다(조건부 update). 다른 트랜잭션이 잠근 주문은 그 트랜잭션이 끝난 뒤의 상태로 다시 본다.
    @Modifying
    @Query("update OrderEntity o set o.status = 'EXPIRED' where o.status = 'PENDING' and o.expiresAt <= :now")
    fun expirePending(@Param("now") now: Instant): Int
}
