package com.esd.payment.application

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.ChargeRequestValidator
import com.esd.payment.domain.ChargeResult
import com.esd.payment.domain.CurrentTime
import com.esd.payment.domain.WalletBalanceChanger
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 구매자의 재화를 충전한다. PG가 없어 요청한 금액을 그대로 잔액에 더한다.
@Service
class ChargeWallet(
    private val chargeRequestValidator: ChargeRequestValidator,
    private val walletBalanceChanger: WalletBalanceChanger,
    private val currentTime: CurrentTime,
) {
    // 잔액 행 잠금, 멱등 키 확인, 잔액 변경, 원장 기록을 한 트랜잭션으로 묶는다.
    @Transactional
    fun execute(accountId: AccountId, requestId: String?, amount: Long?): ChargeResult {
        val request = chargeRequestValidator.validate(requestId, amount)
        return walletBalanceChanger.charge(accountId, request, currentTime.now())
    }
}
