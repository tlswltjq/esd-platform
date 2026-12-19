package com.esd.payment.storage

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.PaymentId
import com.esd.payment.domain.WalletEntry
import com.esd.payment.domain.WalletEntryId
import com.esd.payment.domain.WalletEntryType
import org.springframework.stereotype.Repository

// Data Access 레이어. 원장의 저장소다. table wallet_entry를 읽고 쓴다. domain 값(WalletEntry)을 받고 돌려준다.
@Repository
class WalletEntryRepository(
    private val walletEntryJpaRepository: WalletEntryJpaRepository,
) {
    // 그 계정이 그 멱등 키로 한 충전. 많아야 하나다.
    fun findByRequestId(accountId: AccountId, requestId: String): WalletEntry? =
        walletEntryJpaRepository.findByAccountIdAndRequestId(accountId.value, requestId)?.toWalletEntry()

    // 원장에 한 줄을 더한다.
    fun append(entry: WalletEntry) {
        walletEntryJpaRepository.save(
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
