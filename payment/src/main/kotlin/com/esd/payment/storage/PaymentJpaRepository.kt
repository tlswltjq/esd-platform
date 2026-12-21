package com.esd.payment.storage

import jakarta.persistence.LockModeType
import jakarta.persistence.QueryHint
import java.time.Instant
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.jpa.repository.QueryHints
import org.springframework.data.repository.query.Param

interface PaymentJpaRepository : JpaRepository<PaymentEntity, String> {
    // 그 계정이 그 주문에 만든 취소되지 않은 결제가 없으면 PROCESSING 결제를 만든다. 있으면 아무것도 하지 않는다.
    // 같은 계정의 같은 주문 요청이 동시에 와도 행은 하나다(uq_payment_order_account_active).
    @Modifying
    @Query(
        value = """
            insert into payment (id, order_id, account_id, method, status, created_at)
            values (:paymentId, :orderId, :accountId, :method, 'PROCESSING', :now)
            on conflict (order_id, account_id) where status <> 'CANCELED' do nothing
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

    // 그 계정이 그 주문에 만든 취소되지 않은 결제. 많아야 하나다.
    @Query("select p from PaymentEntity p where p.orderId = :orderId and p.accountId = :accountId and p.status <> 'CANCELED'")
    fun findActive(@Param("orderId") orderId: String, @Param("accountId") accountId: String): PaymentEntity?

    // 그 계정이 그 주문에 만든 그 상태의 결제 가운데 가장 최근에 만든 것.
    fun findFirstByOrderIdAndAccountIdAndStatusOrderByCreatedAtDescPaymentIdDesc(
        orderId: String,
        accountId: String,
        status: String,
    ): PaymentEntity?

    // createdAt이 before 이전인 PROCESSING 결제를 오래된 순으로 잠그고 읽는다. 몇 건을 읽을지는 limit으로 준다.
    // 다른 트랜잭션이 잠근 행은 건너뛴다(for update skip locked). lock timeout -2가 skip locked를 뜻한다.
    // 지금 처리 중인 결제는 PaymentProcessor가 잠그고 있어 여기에 잡히지 않는다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("select p from PaymentEntity p where p.status = 'PROCESSING' and p.createdAt <= :before order by p.createdAt")
    fun findStaleForUpdate(@Param("before") before: Instant, limit: Limit): List<PaymentEntity>

    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 결제의 다른 요청은 여기서 기다린다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentEntity p where p.paymentId = :paymentId")
    fun findForUpdate(@Param("paymentId") paymentId: String): PaymentEntity?

    fun findByPaymentIdAndAccountId(paymentId: String, accountId: String): PaymentEntity?
}
