package com.esd.auth.storage

import org.springframework.data.jpa.repository.JpaRepository

interface AccountJpaRepository : JpaRepository<AccountEntity, String> {
    fun existsByLoginId(loginId: String): Boolean

    fun existsByTypeAndEmail(type: String, email: String): Boolean

    fun findByLoginId(loginId: String): AccountEntity?
}
