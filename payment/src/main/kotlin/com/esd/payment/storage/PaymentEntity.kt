package com.esd.payment.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

// 주문 결제의 시도 하나. 행은 PaymentRepository.insertIfAbsent가 만들고, 상태는 잠근 뒤에 바꾼다.
@Entity
@Table(name = "payment")
class PaymentEntity(
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val paymentId: String,

    @Column(name = "order_id", nullable = false, length = 36)
    val orderId: String,

    @Column(name = "account_id", nullable = false, length = 36)
    val accountId: String,

    @Column(name = "method", nullable = false, length = 20)
    val method: String,

    @Column(name = "amount")
    var amount: Long?,

    @Column(name = "currency", length = 3)
    var currency: String?,

    @Column(name = "status", nullable = false, length = 20)
    var status: String,

    @Column(name = "result_sent", nullable = false)
    var resultSent: Boolean,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,

    @Column(name = "paid_at")
    var paidAt: Instant?,
)
