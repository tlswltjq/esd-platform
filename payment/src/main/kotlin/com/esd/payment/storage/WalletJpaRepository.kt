package com.esd.payment.storage

import jakarta.persistence.LockModeType
import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface WalletJpaRepository : JpaRepository<WalletEntity, String> {
    // 그 계정의 잔액 행이 없으면 잔액 0으로 만든다. 있으면 아무것도 하지 않는다.
    // 같은 계정의 첫 요청이 동시에 와도 행은 하나다. 늦은 쪽은 앞의 트랜잭션이 끝날 때까지 기다린다.
    @Modifying
    @Query(
        value = "insert into wallet (account_id, balance, updated_at) values (:accountId, 0, :now) on duplicate key update account_id = account_id",
        nativeQuery = true,
    )
    fun insertIfAbsent(@Param("accountId") accountId: String, @Param("now") now: Instant): Int

    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 다른 트랜잭션은 이 행을 잠그거나 바꾸지 못한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from WalletEntity w where w.accountId = :accountId")
    fun findForUpdate(@Param("accountId") accountId: String): WalletEntity?
}
