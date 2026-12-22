package com.esd.payment.application

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.ChargeRequestValidator
import com.esd.payment.domain.ChargeResult
import com.esd.payment.domain.WalletBalanceChanger
import com.esd.payment.domain.WalletOpener
import org.springframework.stereotype.Service

// Business 레이어. 구매자의 재화를 충전한다. PG가 없어 요청한 금액을 그대로 잔액에 더한다.
@Service
class ChargeWallet(
    private val chargeRequestValidator: ChargeRequestValidator,
    private val walletOpener: WalletOpener,
    private val walletBalanceChanger: WalletBalanceChanger,
) {
    // 순서는 둘이고 따로 커밋한다. 그래서 execute에는 @Transactional을 붙이지 않는다. 트랜잭션은 Implement가 연다.
    //   1. 잔액 행이 없으면 만든다(잔액 0).
    //   2. 잔액 행 잠금, 멱등 키 확인, 잔액 변경, 원장 기록을 한 트랜잭션으로 한다.
    fun execute(accountId: AccountId, requestId: String?, amount: Long?): ChargeResult {
        val request = chargeRequestValidator.validate(requestId, amount)
        // 1.
        walletOpener.openIfAbsent(accountId)
        // 2.
        return walletBalanceChanger.charge(accountId, request)
    }
}
