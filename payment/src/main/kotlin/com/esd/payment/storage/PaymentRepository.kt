package com.esd.payment.storage

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.ActivePaymentExistsException
import com.esd.payment.domain.ConcurrentPaymentStartException
import com.esd.payment.domain.OrderId
import com.esd.payment.domain.Payment
import com.esd.payment.domain.PaymentId
import com.esd.payment.domain.PaymentMethod
import com.esd.payment.domain.PaymentStatus
import java.sql.SQLException
import java.time.Instant
import org.springframework.data.domain.Limit
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.PessimisticLockingFailureException
import org.springframework.stereotype.Repository

// Data Access 레이어. 결제의 저장소다(store = 저장소). table payment를 읽고 쓴다.
// domain 값(Payment)을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
@Repository
class PaymentRepository(
    private val paymentJpaRepository: PaymentJpaRepository,
) {
    // PROCESSING 결제를 만든다. 그 계정이 그 주문에 만든 취소되지 않은 결제가 이미 있으면 ActivePaymentExistsException이다.
    // 같은 주문의 다른 생성과 deadlock이 되어 되돌려졌으면 ConcurrentPaymentStartException이다(#518).
    // 예외가 나면 이 호출을 감싼 트랜잭션은 rollback으로 표시된다. 그래서 이것만 하는 트랜잭션에서 부른다(PaymentAppender).
    fun insert(id: PaymentId, orderId: OrderId, accountId: AccountId, method: PaymentMethod, now: Instant) {
        try {
            paymentJpaRepository.insert(id.value, orderId.value, accountId.value, method.name, now)
        } catch (e: DataIntegrityViolationException) {
            // 다른 제약의 위반은 그대로 던진다.
            val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
            if (violated.contains(UNIQUE_ACTIVE_CONSTRAINT)) {
                throw ActivePaymentExistsException()
            }
            throw e
        } catch (e: PessimisticLockingFailureException) {
            // deadlock으로 이 insert가 되돌려졌다(MySQL 1213, SQLSTATE 40001). 잠금 대기 시간 초과 같은 다른 실패는 그대로 던진다.
            if ((e.rootCause as? SQLException)?.sqlState != DEADLOCK_SQL_STATE) {
                throw e
            }
            throw ConcurrentPaymentStartException()
        }
    }

    // 그 계정이 그 주문에 만든 취소되지 않은 결제. 많아야 하나다.
    fun findActive(orderId: OrderId, accountId: AccountId): Payment? =
        paymentJpaRepository.findActive(orderId.value, accountId.value)?.toPayment()

    // 그 계정이 그 주문에 만든 취소된 결제의 id 전부. 최근에 만든 것부터다.
    fun findCanceledIds(orderId: OrderId, accountId: AccountId): List<PaymentId> =
        paymentJpaRepository.findCanceledIds(orderId.value, accountId.value).map { PaymentId(it) }

    fun findByIdAndAccountId(id: PaymentId, accountId: AccountId): Payment? =
        paymentJpaRepository.findByPaymentIdAndAccountId(id.value, accountId.value)?.toPayment()

    // 행을 잠그고 지금 값을 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 결제의 다른 요청은 여기서 기다린다.
    fun lock(id: PaymentId): Payment? = paymentJpaRepository.findForUpdate(id.value)?.toPayment()

    // before 이전에 만든 PROCESSING 결제 가운데 가장 오래된 하나를 잠그고 읽는다. 다른 트랜잭션이 잠근 결제는 건너뛴다.
    // 두 단계다. 후보의 id를 잠금 없이 읽고, primary key로 하나씩 잠근다.
    // REPEATABLE READ에서 조건으로 찾는 잠금 조회는 읽은 index 범위를 모두 잠가서, 새 결제를 넣는 쪽까지 기다리게 한다.
    // 읽은 후보를 하나도 잠그지 못했으면(모두 다른 트랜잭션이 잡고 있다) 그 뒤의 후보를 이어서 읽는다.
    fun lockStale(before: Instant): Payment? {
        var afterCreatedAt = Instant.EPOCH
        var afterId = ""
        while (true) {
            val candidates = paymentJpaRepository.findStaleCandidates(before, afterCreatedAt, afterId, Limit.of(STALE_CANDIDATES))
            if (candidates.isEmpty()) {
                return null
            }
            candidates.firstNotNullOfOrNull { paymentJpaRepository.findProcessingForUpdateSkipLocked(it.paymentId) }
                ?.let { return it.toPayment() }
            afterCreatedAt = candidates.last().createdAt
            afterId = candidates.last().paymentId
        }
    }

    // 바뀔 수 있는 값(금액, 통화, 상태, 결제 시각)을 저장한다. 트랜잭션 안에서, lock으로 잠근 결제에 쓴다.
    fun update(payment: Payment) {
        val entity = paymentJpaRepository.findById(payment.id.value).orElseThrow { IllegalStateException("결제가 없다") }
        entity.amount = payment.amount
        entity.currency = payment.currency
        entity.status = payment.status.name
        entity.paidAt = payment.paidAt
    }

    private companion object {
        // 한 번에 읽는 후보의 수. 모두 다른 트랜잭션이 잠갔으면 그 뒤의 후보를 같은 수만큼 이어서 읽는다.
        const val STALE_CANDIDATES = 10

        // 주문과 계정마다 취소되지 않은 결제는 하나라는 유일 제약의 이름(V2__create_payment.sql).
        const val UNIQUE_ACTIVE_CONSTRAINT = "uq_payment_order_account_active"

        // 직렬화 실패(deadlock으로 되돌림)의 SQLSTATE.
        const val DEADLOCK_SQL_STATE = "40001"
    }

    private fun PaymentEntity.toPayment(): Payment = Payment(
        id = PaymentId(paymentId),
        orderId = OrderId(orderId),
        accountId = AccountId(accountId),
        method = PaymentMethod.valueOf(method),
        amount = amount,
        currency = currency,
        status = PaymentStatus.valueOf(status),
        createdAt = createdAt,
        paidAt = paidAt,
    )
}
