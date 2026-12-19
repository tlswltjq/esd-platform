package com.esd.payment.storage

import jakarta.persistence.LockModeType
import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface PaymentRepository : JpaRepository<PaymentEntity, String> {
    // 그 주문에 취소되지 않은 결제가 없으면 PROCESSING 결제를 만든다. 있으면 아무것도 하지 않는다.
    // 같은 주문의 요청이 동시에 와도 행은 하나다(uq_payment_order_active).
    @Modifying
    @Query(
        value = """
            insert into payment (id, order_id, account_id, method, status, result_sent, created_at)
            values (:paymentId, :orderId, :accountId, :method, 'PROCESSING', false, :now)
            on conflict (order_id) where status <> 'CANCELED' do nothing
        """,
        nativeQuery = true,
    )
    fun insertIfAbsent(
        @Param("paymentId") paymentId: String,
        @Param("orderId") orderId: String,
        @Param("accountId") accountId: String,
        @Param("method") method: String,
        @Param("now") now: Instant,
    ): Int

    // 그 주문의 취소되지 않은 결제. 많아야 하나다.
    @Query("select p from PaymentEntity p where p.orderId = :orderId and p.status <> 'CANCELED'")
    fun findActiveByOrderId(@Param("orderId") orderId: String): PaymentEntity?

    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 결제의 다른 요청은 여기서 기다린다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentEntity p where p.paymentId = :paymentId")
    fun findForUpdate(@Param("paymentId") paymentId: String): PaymentEntity?

    fun findByPaymentIdAndAccountId(paymentId: String, accountId: String): PaymentEntity?

    fun findByOrderIdAndAccountIdAndStatusAndResultSent(
        orderId: String,
        accountId: String,
        status: String,
        resultSent: Boolean,
    ): List<PaymentEntity>
}
