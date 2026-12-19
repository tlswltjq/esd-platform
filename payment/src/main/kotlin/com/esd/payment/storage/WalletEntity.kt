package com.esd.payment.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

// 계정 하나의 잔액. 행은 WalletJpaRepository.insertIfAbsent가 만들고, 잔액은 잠근 뒤에 바꾼다.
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
)
