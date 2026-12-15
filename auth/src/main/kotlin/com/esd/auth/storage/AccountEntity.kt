package com.esd.auth.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import jakarta.persistence.Table
import jakarta.persistence.Transient
import java.time.Instant
import org.springframework.data.domain.Persistable

@Entity
@Table(name = "account")
class AccountEntity(
    // 앱이 만든 값을 그대로 쓴다. DB가 번호를 매기지 않는다.
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val accountId: String,

    @Column(name = "email", nullable = false, length = 254)
    val email: String,

    @Column(name = "password_hash", nullable = false, length = 100)
    val passwordHash: String,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,
) : Persistable<String> {
    // id를 앱이 정하면 Spring Data는 id만 보고 새 행인지 알 수 없다.
    // 직접 알려 주지 않으면 저장할 때마다 SELECT를 먼저 한다.
    @Transient
    private var new: Boolean = true

    override fun getId(): String = accountId

    override fun isNew(): Boolean = new

    @PostPersist
    @PostLoad
    protected fun markNotNew() {
        new = false
    }

    companion object {
        // V1__create_account.sql의 유일 제약 이름. 제약 위반을 "이미 있는 이메일"로 알아보는 데 쓴다.
        const val UNIQUE_EMAIL_CONSTRAINT = "uq_account_email"
    }
}
