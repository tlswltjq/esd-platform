package com.esd.payment.application

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.Wallet
import com.esd.payment.domain.WalletReader
import org.springframework.stereotype.Service

// Business 레이어. 구매자의 재화 잔액을 읽는다.
// 조회 한 번이라 트랜잭션을 열지 않는다.
@Service
class GetMyWallet(
    private val walletReader: WalletReader,
) {
    fun execute(accountId: AccountId): Wallet = walletReader.get(accountId)
}
