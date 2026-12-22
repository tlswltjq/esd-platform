package com.esd.order.storage

import java.time.Instant
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface OrderJpaRepository : JpaRepository<OrderEntity, String> {
    fun findByBuyerIdAndRequestId(buyerId: String, requestId: String): OrderEntity?

    fun findByOrderIdAndBuyerId(orderId: String, buyerId: String): OrderEntity?

    fun findByBuyerId(buyerId: String, pageable: Pageable): Page<OrderEntity>

    // 아래 다섯은 "지금 상태를 보고 바꾼다"를 DB의 한 문장으로 한다. 바꾼 행의 수(1 또는 0)를 돌려준다.
    // 같은 주문에 동시에 온 전환은 먼저 닿은 하나만 통과하고, 늦은 쪽은 앞의 트랜잭션이 끝난 뒤 0을 받는다.

    // 그 구매자의 PENDING이고 만료 전인 주문을 결제 중으로 바꾼다.
    @Modifying
    @Query(
        """
            update OrderEntity o
            set o.status = 'PAYMENT_PROCESSING', o.paymentId = :paymentId
            where o.orderId = :id and o.buyerId = :buyerId and o.status = 'PENDING' and o.expiresAt > :now
        """,
    )
    fun admitIfPending(
        @Param("id") id: String,
        @Param("buyerId") buyerId: String,
        @Param("paymentId") paymentId: String,
        @Param("now") now: Instant,
    ): Int

    // 그 구매자의 주문이 앞 결제들(replaces) 가운데 하나로 결제 중이고 만료 전이면 결제 id를 새 결제로 바꾼다.
    @Modifying
    @Query(
        """
            update OrderEntity o
            set o.paymentId = :paymentId
            where o.orderId = :id and o.buyerId = :buyerId and o.status = 'PAYMENT_PROCESSING'
              and o.paymentId in :replaces and o.expiresAt > :now
        """,
    )
    fun replacePayment(
        @Param("id") id: String,
        @Param("buyerId") buyerId: String,
        @Param("replaces") replaces: List<String>,
        @Param("paymentId") paymentId: String,
        @Param("now") now: Instant,
    ): Int

    // 그 결제로 결제 중인 주문을 PAID나 FAILED로 끝낸다.
    @Modifying
    @Query("update OrderEntity o set o.status = :status where o.orderId = :id and o.status = 'PAYMENT_PROCESSING' and o.paymentId = :paymentId")
    fun closeIfProcessing(@Param("id") id: String, @Param("paymentId") paymentId: String, @Param("status") status: String): Int

    // 그 결제로 결제 중인 주문을 PENDING으로 되돌린다. 결제 id를 비운다.
    @Modifying
    @Query(
        """
            update OrderEntity o
            set o.status = 'PENDING', o.paymentId = null
            where o.orderId = :id and o.status = 'PAYMENT_PROCESSING' and o.paymentId = :paymentId
        """,
    )
    fun reopenIfProcessing(@Param("id") id: String, @Param("paymentId") paymentId: String): Int

    // 만료 시각이 지난 PENDING 주문을 모두 EXPIRED로 바꾼다. 바꾼 행의 수를 돌려준다.
    @Modifying
    @Query("update OrderEntity o set o.status = 'EXPIRED' where o.status = 'PENDING' and o.expiresAt <= :now")
    fun expirePending(@Param("now") now: Instant): Int
}
