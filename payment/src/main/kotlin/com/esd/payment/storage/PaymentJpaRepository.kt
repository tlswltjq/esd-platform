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
    // PROCESSING 결제를 만든다. 그 계정이 그 주문에 만든 취소되지 않은 결제가 이미 있으면 유일 제약 위반 예외다(PaymentRepository가 받는다).
    // 같은 계정의 같은 주문 요청이 동시에 와도 행은 하나다(uq_payment_order_account_active).
    // 그 유일 제약은 generated column active(취소되지 않았으면 1, 취소면 null)를 넣어 건 것이라, 취소된 결제와는 겹치지 않는다.
    //
    // 다른 "없으면 넣기"와 달리 on duplicate key update를 쓰지 않는다. deadlock이 난다.
    //   on duplicate key update는 겹친 유일 index 항목을 X로 잠근 다음 그 행(primary key)의 잠금을 기다린다.
    //   그 행은 PaymentProcessor가 order의 답을 기다리며 잠그고 있고, 취소로 바꿀 때 그 유일 index 항목(active 1 -> null)을 고쳐야 한다.
    //   서로 상대가 쥔 것을 기다린다. MySQL은 취소하는 쪽을 되돌렸다.
    // 그냥 insert는 겹친 것을 알면 그 행을 기다리지 않고 바로 오류로 끝난다.
    @Modifying
    @Query(
        value = """
            insert into payment (id, order_id, account_id, method, status, created_at)
            values (:paymentId, :orderId, :accountId, :method, 'PROCESSING', :now)
        """,
        nativeQuery = true,
    )
    fun insert(
        @Param("paymentId") paymentId: String,
        @Param("orderId") orderId: String,
        @Param("accountId") accountId: String,
        @Param("method") method: String,
        @Param("now") now: Instant,
    ): Int

    // 그 계정이 그 주문에 만든 취소되지 않은 결제. 많아야 하나다.
    @Query("select p from PaymentEntity p where p.orderId = :orderId and p.accountId = :accountId and p.status <> 'CANCELED'")
    fun findActive(@Param("orderId") orderId: String, @Param("accountId") accountId: String): PaymentEntity?

    // 그 계정이 그 주문에 만든 취소된 결제의 id. 최근에 만든 것부터다.
    @Query(
        """
        select p.paymentId from PaymentEntity p
        where p.orderId = :orderId and p.accountId = :accountId and p.status = 'CANCELED'
        order by p.createdAt desc, p.paymentId desc
        """,
    )
    fun findCanceledIds(@Param("orderId") orderId: String, @Param("accountId") accountId: String): List<String>

    // createdAt이 before 이전인 PROCESSING 결제를 오래된 순으로 읽는다. 잠그지 않는다. 몇 건을 읽을지는 limit으로 준다.
    // (afterCreatedAt, afterId) 뒤의 것만 읽는다(keyset). 앞에서 읽은 후보의 다음 후보를 이어서 읽을 때 쓴다.
    @Query(
        """
        select p.paymentId as paymentId, p.createdAt as createdAt from PaymentEntity p
        where p.status = 'PROCESSING' and p.createdAt <= :before
          and (p.createdAt > :afterCreatedAt or (p.createdAt = :afterCreatedAt and p.paymentId > :afterId))
        order by p.createdAt, p.paymentId
        """,
    )
    fun findStaleCandidates(
        @Param("before") before: Instant,
        @Param("afterCreatedAt") afterCreatedAt: Instant,
        @Param("afterId") afterId: String,
        limit: Limit,
    ): List<StaleCandidateRow>

    // 그 결제가 아직 PROCESSING이면 잠그고 읽는다. 다른 트랜잭션이 잠갔으면 기다리지 않고 null이다
    // (for update skip locked. lock timeout -2가 skip locked를 뜻한다).
    // 잠금 조회라 지금 값을 본다. findStaleCandidates로 읽은 뒤에 끝난 결제는 여기서 걸러진다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("select p from PaymentEntity p where p.paymentId = :paymentId and p.status = 'PROCESSING'")
    fun findProcessingForUpdateSkipLocked(@Param("paymentId") paymentId: String): PaymentEntity?

    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 결제의 다른 요청은 여기서 기다린다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentEntity p where p.paymentId = :paymentId")
    fun findForUpdate(@Param("paymentId") paymentId: String): PaymentEntity?

    fun findByPaymentIdAndAccountId(paymentId: String, accountId: String): PaymentEntity?
}

// 오래된 결제의 후보. 다음 후보를 이어서 읽는 기준(만든 시각, id)이다.
interface StaleCandidateRow {
    val paymentId: String
    val createdAt: Instant
}
