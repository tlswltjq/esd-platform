package com.esd.payment.storage

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.Wallet
import java.time.Instant
import org.springframework.stereotype.Repository

// Data Access 레이어. 잔액의 저장소다. table wallet을 읽고 쓴다. domain 값(Wallet)을 받고 돌려준다.
@Repository
class WalletRepository(
    private val walletJpaRepository: WalletJpaRepository,
) {
    // 잔액 행이 없는 계정은 null이다.
    fun find(accountId: AccountId): Wallet? = walletJpaRepository.findById(accountId.value).map { it.toWallet() }.orElse(null)

    // 그 계정의 잔액 행이 없으면 잔액 0으로 만든다. 있으면 아무것도 하지 않는다.
    fun insertIfAbsent(accountId: AccountId, now: Instant) {
        walletJpaRepository.insertIfAbsent(accountId.value, now)
    }

    // 행을 잠그고 지금 값을 읽는다(select ... for update). 트랜잭션이 끝날 때까지 다른 트랜잭션은 이 행을 잠그거나 바꾸지 못한다.
    fun lock(accountId: AccountId): Wallet? = walletJpaRepository.findForUpdate(accountId.value)?.toWallet()

    // 잔액을 저장한다. 트랜잭션 안에서, lock으로 잠근 잔액에 쓴다.
    fun update(wallet: Wallet, now: Instant) {
        val entity = walletJpaRepository.findById(wallet.accountId.value).orElseThrow { IllegalStateException("잔액 행이 없다") }
        entity.balance = wallet.balance
        entity.updatedAt = now
    }

    private fun WalletEntity.toWallet(): Wallet = Wallet(AccountId(accountId), balance)
}
