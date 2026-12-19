package com.esd.auth.storage

import org.springframework.data.jpa.repository.JpaRepository

interface AccessTokenJpaRepository : JpaRepository<AccessTokenEntity, Long> {
    fun findByTokenHash(tokenHash: String): AccessTokenEntity?
}
