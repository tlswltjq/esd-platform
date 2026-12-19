package com.esd.payment.domain

import com.esd.payment.storage.WalletRepository
import org.springframework.stereotype.Component

// Implement 레이어. 잔액 조회를 맡는다.
@Component
class WalletReader(
    private val walletRepository: WalletRepository,
) {
    // 한 번도 충전하지 않은 계정은 잔액 0이다.
    fun get(accountId: AccountId): Wallet = walletRepository.find(accountId) ?: Wallet(accountId, 0L)
}
