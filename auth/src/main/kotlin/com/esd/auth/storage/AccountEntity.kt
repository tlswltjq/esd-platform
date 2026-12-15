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

    // 사람이 로그인할 때 치는 값. 전체에서 유일하다.
    @Column(name = "login_id", nullable = false, length = 20)
    val loginId: String,

    // 계정 타입의 이름(MEMBER, CREATOR). 가입 뒤에 바뀌지 않는다.
    @Column(name = "type", nullable = false, length = 20)
    val type: String,

    // 같은 타입 안에서만 유일하다.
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
        // V4__login_id_and_account_type.sql의 유일 제약 이름. 제약 위반이 어느 중복인지 알아보는 데 쓴다.
        const val UNIQUE_LOGIN_ID_CONSTRAINT = "uq_account_login_id"
        const val UNIQUE_TYPE_EMAIL_CONSTRAINT = "uq_account_type_email"
    }
}
