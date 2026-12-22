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

// 계정 하나의 잔액. 행은 WalletRepository.appendIfAbsent가 만들고, 잔액은 잠근 뒤에 바꾼다.
@Entity
@Table(name = "wallet")
class WalletEntity(
    // auth의 계정 id.
    @Id
    @Column(name = "account_id", nullable = false, length = 36)
    val accountId: String,

    @Column(name = "balance", nullable = false)
    var balance: Long,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant,
) : Persistable<String> {
    // id를 앱이 정하므로 JPA는 id만 보고 새 행인지 알 수 없다. 알려 주지 않으면 저장 전에 select를 한 번 더 한다.
    @Transient
    private var new: Boolean = true

    override fun getId(): String = accountId

    override fun isNew(): Boolean = new

    @PostPersist
    @PostLoad
    protected fun markNotNew() {
        new = false
    }
}
