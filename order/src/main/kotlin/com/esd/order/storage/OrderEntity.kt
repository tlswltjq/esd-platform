package com.esd.order.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import jakarta.persistence.Table
import jakarta.persistence.Transient
import java.time.Instant
import org.springframework.data.domain.Persistable

// table 이름은 orders다. order가 SQL 예약어라서다.
@Entity
@Table(name = "orders")
class OrderEntity(
    // 앱이 만든 값을 그대로 쓴다. DB가 번호를 매기지 않는다.
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val orderId: String,

    @Column(name = "buyer_id", nullable = false, length = 36)
    val buyerId: String,

    @Column(name = "request_id", nullable = false, length = 36)
    val requestId: String,

    @Column(name = "product_code", nullable = false, length = 50)
    val productCode: String,

    @Column(name = "title", nullable = false, length = 200)
    val title: String,

    @Column(name = "content_version", nullable = false)
    val contentVersion: Long,

    @Column(name = "amount", nullable = false)
    val amount: Long,

    @Column(name = "currency", nullable = false, length = 3)
    val currency: String,

    @Column(name = "status", nullable = false, length = 20)
    var status: String,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,

    @Column(name = "expires_at", nullable = false)
    val expiresAt: Instant,

    // 이 주문을 결제 중이거나 결제를 끝낸 payment의 결제 id. 상태 전환(OrderRepository.update)이 채우고 비운다.
    @Column(name = "payment_id", length = 36)
    var paymentId: String? = null,

    // 주문이 PAID가 된 시각. 상태 전환(OrderRepository.update)이 채운다.
    @Column(name = "paid_at")
    var paidAt: Instant? = null,
) : Persistable<String> {
    // id를 앱이 정하므로 JPA는 id만 보고 새 행인지 알 수 없다. 알려 주지 않으면 저장 전에 select를 한 번 더 한다.
    @Transient
    private var new: Boolean = true

    override fun getId(): String = orderId

    override fun isNew(): Boolean = new

    @PostPersist
    @PostLoad
    protected fun markNotNew() {
        new = false
    }

    companion object {
        // V1__create_orders.sql의 유일 제약 이름. 제약 위반이 멱등 키 중복인지 알아보는 데 쓴다.
        const val UNIQUE_REQUEST_CONSTRAINT = "uq_orders_buyer_request"
    }
}
