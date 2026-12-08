package com.esd.auth.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "account")
class AccountEntity(
    @Column(name = "email", nullable = false, length = 254)
    val email: String,

    @Column(name = "password_hash", nullable = false, length = 100)
    val passwordHash: String,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant,
) {
    // DB가 번호를 매긴다. 저장 전에는 null이다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    var id: Long? = null
        protected set

    companion object {
        // V1__create_account.sql의 유일 제약 이름. 제약 위반을 "이미 있는 이메일"로 알아보는 데 쓴다.
        const val UNIQUE_EMAIL_CONSTRAINT = "uq_account_email"
    }
}
