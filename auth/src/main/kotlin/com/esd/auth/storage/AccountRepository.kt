package com.esd.auth.storage

import org.springframework.data.jpa.repository.JpaRepository

interface AccountRepository : JpaRepository<AccountEntity, String> {
    fun existsByEmail(email: String): Boolean

    fun findByEmail(email: String): AccountEntity?
}
