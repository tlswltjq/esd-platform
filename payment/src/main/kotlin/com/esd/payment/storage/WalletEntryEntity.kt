package com.esd.payment.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import jakarta.persistence.Table
import jakarta.persistence.Transient
import java.time.Instant
import org.springframework.data.domain.Persistable

// 원장의 한 줄. 넣기만 하고 고치지 않는다.
@Entity
@Table(name = "wallet_entry")
class WalletEntryEntity(
    // 앱이 만든 값을 그대로 쓴다. DB가 번호를 매기지 않는다.
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val entryId: String,

    @Column(name = "account_id", nullable = false, length = 36)
    val accountId: String,

    @Column(name = "type", nullable = false, length = 20)
    val type: String,

    @Column(name = "amount", nullable = false)
    val amount: Long,

    @Column(name = "balance_after", nullable = false)
    val balanceAfter: Long,

    // 충전의 멱등 키. 충전에만 있다.
    @Column(name = "request_id", length = 36)
    val requestId: String?,

    // 차감한 결제의 id. 결제에만 있다.
    @Column(name = "payment_id", length = 36)
    val paymentId: String?,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,
) : Persistable<String> {
    // id를 앱이 정하므로 JPA는 id만 보고 새 행인지 알 수 없다. 알려 주지 않으면 저장 전에 select를 한 번 더 한다.
    @Transient
    private var new: Boolean = true

    override fun getId(): String = entryId

    override fun isNew(): Boolean = new

    @PostPersist
    @PostLoad
    protected fun markNotNew() {
        new = false
    }
}
