package com.esd.payment.storage

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface WalletJpaRepository : JpaRepository<WalletEntity, String> {
    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 다른 트랜잭션은 이 행을 잠그거나 바꾸지 못한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from WalletEntity w where w.accountId = :accountId")
    fun findForUpdate(@Param("accountId") accountId: String): WalletEntity?
}
