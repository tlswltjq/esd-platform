package com.esd.payment.domain

import com.esd.payment.storage.WalletEntryEntity
import com.esd.payment.storage.WalletEntryRepository
import com.esd.payment.storage.WalletRepository
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 잔액 변경을 맡는다. 잔액을 바꿀 때마다 원장에 한 줄을 더한다.
// 모두 트랜잭션 안에서 호출한다(ChargeWallet, PaymentProcessor).
@Component
class WalletUpdater(
    private val walletRepository: WalletRepository,
    private val walletEntryRepository: WalletEntryRepository,
) {
    // 그 계정의 잔액 행을 잠근다. 행이 없으면 잔액 0으로 만든 뒤 잠근다.
    // 트랜잭션이 끝날 때까지 같은 계정의 다른 잔액 변경은 여기서 기다린다. 그래서 한 계정의 변경은 하나씩 순서대로 반영된다.
    fun lock(accountId: AccountId, now: Instant) {
        walletRepository.insertIfAbsent(accountId.value, now)
        walletRepository.findForUpdate(accountId.value) ?: throw IllegalStateException("방금 만든 잔액 행이 없다")
    }

    // 잔액을 늘리고 원장에 충전 한 줄을 더한다. lock을 먼저 호출해야 한다.
    fun charge(accountId: AccountId, request: ChargeRequest, now: Instant): WalletEntry {
        val wallet = walletRepository.findForUpdate(accountId.value) ?: throw IllegalStateException("잠근 잔액 행이 없다")
        val balanceAfter = wallet.balance + request.amount
        if (balanceAfter > MAX_BALANCE) {
            throw BalanceLimitExceededException()
        }
        wallet.balance = balanceAfter
        wallet.updatedAt = now
        val entry = WalletEntry(
            id = WalletEntryId.generate(),
            accountId = accountId,
            type = WalletEntryType.CHARGE,
            amount = request.amount,
            balanceAfter = balanceAfter,
            requestId = request.requestId,
            paymentId = null,
            createdAt = now,
        )
        save(entry)
        return entry
    }

    // 잔액이 충분하면 줄이고 원장에 결제 한 줄을 더한 뒤 true다. 부족하면 아무것도 바꾸지 않고 false다.
    // 잔액 행을 먼저 잠근다(없으면 만든다). 잠근 뒤에 잔액을 확인하므로 동시에 온 결제가 같은 잔액을 두 번 쓰지 못한다.
    fun pay(accountId: AccountId, paymentId: PaymentId, amount: Long, now: Instant): Boolean {
        lock(accountId, now)
        val wallet = walletRepository.findForUpdate(accountId.value) ?: throw IllegalStateException("잠근 잔액 행이 없다")
        if (wallet.balance < amount) {
            return false
        }
        wallet.balance -= amount
        wallet.updatedAt = now
        save(
            WalletEntry(
                id = WalletEntryId.generate(),
                accountId = accountId,
                type = WalletEntryType.PAYMENT,
                amount = amount,
                balanceAfter = wallet.balance,
                requestId = null,
                paymentId = paymentId,
                createdAt = now,
            ),
        )
        return true
    }

    private fun save(entry: WalletEntry) {
        walletEntryRepository.save(
            WalletEntryEntity(
                entryId = entry.id.value,
                accountId = entry.accountId.value,
                type = entry.type.name,
                amount = entry.amount,
                balanceAfter = entry.balanceAfter,
                requestId = entry.requestId,
                paymentId = entry.paymentId?.value,
                createdAt = entry.createdAt,
            ),
        )
    }

    companion object {
        // 계정 하나가 가질 수 있는 잔액의 상한.
        const val MAX_BALANCE = 10_000_000L
    }
}
