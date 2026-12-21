package com.esd.payment.storage

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.OrderId
import com.esd.payment.domain.Payment
import com.esd.payment.domain.PaymentId
import com.esd.payment.domain.PaymentMethod
import com.esd.payment.domain.PaymentStatus
import java.time.Instant
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Repository

// Data Access 레이어. 결제의 저장소다(store = 저장소). table payment를 읽고 쓴다.
// domain 값(Payment)을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
@Repository
class PaymentRepository(
    private val paymentJpaRepository: PaymentJpaRepository,
) {
    // 그 계정이 그 주문에 만든 취소되지 않은 결제가 없으면 PROCESSING 결제를 만든다. 있으면 아무것도 하지 않는다.
    fun insertIfAbsent(id: PaymentId, orderId: OrderId, accountId: AccountId, method: PaymentMethod, now: Instant) {
        paymentJpaRepository.insertIfAbsent(id.value, orderId.value, accountId.value, method.name, now)
    }

    // 그 계정이 그 주문에 만든 취소되지 않은 결제. 많아야 하나다.
    fun findActive(orderId: OrderId, accountId: AccountId): Payment? =
        paymentJpaRepository.findActive(orderId.value, accountId.value)?.toPayment()

    // 그 계정이 그 주문에 만든 취소된 결제 가운데 가장 최근에 만든 것.
    fun findLastCanceled(orderId: OrderId, accountId: AccountId): Payment? =
        paymentJpaRepository.findFirstByOrderIdAndAccountIdAndStatusOrderByCreatedAtDescPaymentIdDesc(
            orderId.value, accountId.value, PaymentStatus.CANCELED.name,
        )?.toPayment()

    fun findByIdAndAccountId(id: PaymentId, accountId: AccountId): Payment? =
        paymentJpaRepository.findByPaymentIdAndAccountId(id.value, accountId.value)?.toPayment()

    // 행을 잠그고 지금 값을 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 결제의 다른 요청은 여기서 기다린다.
    fun lock(id: PaymentId): Payment? = paymentJpaRepository.findForUpdate(id.value)?.toPayment()

    // before 이전에 만든 PROCESSING 결제 가운데 가장 오래된 하나를 잠그고 읽는다. 다른 트랜잭션이 잠근 결제는 건너뛴다.
    fun lockStale(before: Instant): Payment? = paymentJpaRepository.findStaleForUpdate(before, Limit.of(1)).firstOrNull()?.toPayment()

    // 바뀔 수 있는 값(금액, 통화, 상태, 결제 시각)을 저장한다. 트랜잭션 안에서, lock으로 잠근 결제에 쓴다.
    fun update(payment: Payment) {
        val entity = paymentJpaRepository.findById(payment.id.value).orElseThrow { IllegalStateException("결제가 없다") }
        entity.amount = payment.amount
        entity.currency = payment.currency
        entity.status = payment.status.name
        entity.paidAt = payment.paidAt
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
