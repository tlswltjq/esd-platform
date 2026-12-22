package com.esd.payment.storage

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.Wallet
import java.time.Instant
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Repository

// Data Access 레이어. 잔액의 저장소다. table wallet을 읽고 쓴다. domain 값(Wallet)을 받고 돌려준다.
@Repository
class WalletRepository(
    private val walletJpaRepository: WalletJpaRepository,
) {
    // 잔액 행이 없는 계정은 null이다.
    fun find(accountId: AccountId): Wallet? = walletJpaRepository.findById(accountId.value).map { it.toWallet() }.orElse(null)

    fun exists(accountId: AccountId): Boolean = walletJpaRepository.existsById(accountId.value)

    // 그 계정의 잔액 행을 잔액 0으로 만든다. 만들었으면 true, 이미 있으면 false다.
    // 같은 계정의 첫 요청이 동시에 와도 행은 하나다. 늦은 쪽은 primary key 위반을 받고 false다.
    // 그 위반이 나면 이 호출을 감싼 트랜잭션은 rollback으로 표시된다. 그래서 트랜잭션 밖에서 부른다(WalletOpener).
    fun appendIfAbsent(accountId: AccountId, now: Instant): Boolean =
        try {
            // 유일 제약 위반을 여기서 알아채려고 바로 DB에 보낸다. 이 저장 하나가 트랜잭션이다.
            walletJpaRepository.saveAndFlush(WalletEntity(accountId = accountId.value, balance = 0L, updatedAt = now))
            true
        } catch (e: DataIntegrityViolationException) {
            // 다른 제약의 위반은 그대로 던진다.
            val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
            if (!violated.contains(PRIMARY_KEY)) {
                throw e
            }
            false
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

    companion object {
        // MySQL이 primary key 위반에 적는 index 이름. 제약 이름(pk_wallet)이 아니다.
        private const val PRIMARY_KEY = "PRIMARY"
    }
}
