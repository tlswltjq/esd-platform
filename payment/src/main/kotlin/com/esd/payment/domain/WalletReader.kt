package com.esd.payment.domain

import com.esd.payment.storage.WalletEntryEntity
import com.esd.payment.storage.WalletEntryRepository
import com.esd.payment.storage.WalletRepository
import org.springframework.stereotype.Component

// Implement 레이어. 잔액과 원장 조회를 맡는다.
@Component
class WalletReader(
    private val walletRepository: WalletRepository,
    private val walletEntryRepository: WalletEntryRepository,
) {
    // 한 번도 충전하지 않은 계정은 잔액 0이다.
    fun get(accountId: AccountId): Wallet =
        Wallet(accountId, walletRepository.findById(accountId.value).map { it.balance }.orElse(0L))

    // 그 계정이 그 멱등 키로 요청한 충전. 많아야 하나다.
    fun findChargeByRequest(accountId: AccountId, requestId: String): WalletEntry? =
        walletEntryRepository.findByAccountIdAndRequestId(accountId.value, requestId)?.toWalletEntry()

    private fun WalletEntryEntity.toWalletEntry(): WalletEntry = WalletEntry(
        id = WalletEntryId(entryId),
        accountId = AccountId(accountId),
        type = WalletEntryType.valueOf(type),
        amount = amount,
        balanceAfter = balanceAfter,
        requestId = requestId,
        paymentId = paymentId?.let { PaymentId(it) },
        createdAt = createdAt,
    )
}
