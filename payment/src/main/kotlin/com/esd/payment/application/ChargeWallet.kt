package com.esd.payment.application

import com.esd.payment.domain.AccountId
import com.esd.payment.domain.ChargeRequestValidator
import com.esd.payment.domain.ChargeResult
import com.esd.payment.domain.RequestIdReusedException
import com.esd.payment.domain.WalletReader
import com.esd.payment.domain.WalletUpdater
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 구매자의 재화를 충전한다. PG가 없어 요청한 금액을 그대로 잔액에 더한다.
@Service
class ChargeWallet(
    private val chargeRequestValidator: ChargeRequestValidator,
    private val walletUpdater: WalletUpdater,
    private val walletReader: WalletReader,
) {
    // 잔액 행 잠금, 멱등 키 확인, 잔액 변경, 원장 기록을 한 트랜잭션으로 묶는다.
    // 잠금을 먼저 잡아서, 같은 계정의 요청이 동시에 와도 하나씩 순서대로 처리된다.
    // 같은 멱등 키의 요청이 동시에 오면 늦은 쪽은 앞의 충전이 저장된 뒤에 확인하므로 그 충전을 돌려준다.
    @Transactional
    fun execute(accountId: AccountId, requestId: String?, amount: Long?): ChargeResult {
        val request = chargeRequestValidator.validate(requestId, amount)
        // DB(timestamptz)는 마이크로초까지 담는다.
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)

        walletUpdater.lock(accountId, now)

        // 멱등하다. 같은 키의 충전이 있으면 잔액을 바꾸지 않고 그 충전을 돌려준다.
        val existing = walletReader.findChargeByRequest(accountId, request.requestId)
        if (existing != null) {
            if (existing.amount != request.amount) {
                throw RequestIdReusedException()
            }
            return ChargeResult(existing, created = false)
        }
        return ChargeResult(walletUpdater.charge(accountId, request, now), created = true)
    }
}
