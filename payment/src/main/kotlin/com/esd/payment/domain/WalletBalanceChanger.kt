package com.esd.payment.domain

import com.esd.payment.storage.WalletEntryRepository
import com.esd.payment.storage.WalletRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

// Implement 레이어. 잔액 변경을 맡는다. 잔액을 바꿀 때마다 원장에 한 줄을 더한다.
// 잔액 행은 WalletOpener가 먼저 만들어 둔다. 여기서는 그 행을 잠그고 바꾼다.
// 충전은 여기서 트랜잭션을 열고(charge), 결제의 차감은 PaymentProcessor의 트랜잭션 안에서 호출한다(pay).
@Component
class WalletBalanceChanger(
    private val walletRepository: WalletRepository,
    private val walletEntryRepository: WalletEntryRepository,
    private val clock: Clock,
) {
    // 그 계정의 잔액 행을 잠그고 지금 값을 읽는다.
    // 트랜잭션이 끝날 때까지 같은 계정의 다른 잔액 변경은 여기서 기다린다. 그래서 한 계정의 변경은 하나씩 순서대로 반영된다.
    private fun lock(accountId: AccountId): Wallet =
        walletRepository.lock(accountId) ?: throw IllegalStateException("잔액 행이 없다. WalletOpener가 먼저 만든다")

    // 충전한다. 잔액 행을 먼저 잠그므로 같은 계정의 요청이 동시에 와도 하나씩 순서대로 처리된다.
    // 멱등하다. 같은 멱등 키의 충전이 이미 있으면 잔액을 바꾸지 않고 그 충전을 돌려준다(created = false).
    //   같은 키인데 금액이 다르다   -> RequestIdReusedException
    //   잔액 상한을 넘는다          -> BalanceLimitExceededException
    // 잔액 행 잠금, 멱등 키 확인, 잔액 변경, 원장 기록이 한 트랜잭션이고, 그 트랜잭션을 여기서 연다.
    @Transactional
    fun charge(accountId: AccountId, request: ChargeRequest): ChargeResult {
        val now = Instant.now(clock)
        val wallet = lock(accountId)
        val existing = walletEntryRepository.findByRequestId(accountId, request.requestId)
        if (existing != null) {
            if (existing.amount != request.amount) {
                throw RequestIdReusedException()
            }
            return ChargeResult(existing, created = false)
        }
        return ChargeResult(add(wallet, request, now), created = true)
    }

    // 잔액을 늘리고 원장에 충전 한 줄을 더한다.
    private fun add(wallet: Wallet, request: ChargeRequest, now: Instant): WalletEntry {
        val accountId = wallet.accountId
        val balanceAfter = wallet.balance + request.amount
        if (balanceAfter > MAX_BALANCE) {
            throw BalanceLimitExceededException()
        }
        walletRepository.update(wallet.copy(balance = balanceAfter), now)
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
        walletEntryRepository.append(entry)
        return entry
    }

    // 잔액이 충분하면 줄이고 원장에 결제 한 줄을 더한 뒤 true다. 부족하면 아무것도 바꾸지 않고 false다.
    // 잔액 행을 먼저 잠근다. 잠근 뒤에 잔액을 확인하므로 동시에 온 결제가 같은 잔액을 두 번 쓰지 못한다.
    fun pay(accountId: AccountId, paymentId: PaymentId, amount: Long, now: Instant): Boolean {
        val wallet = lock(accountId)
        if (wallet.balance < amount) {
            return false
        }
        val balanceAfter = wallet.balance - amount
        walletRepository.update(wallet.copy(balance = balanceAfter), now)
        walletEntryRepository.append(
            WalletEntry(
                id = WalletEntryId.generate(),
                accountId = accountId,
                type = WalletEntryType.PAYMENT,
                amount = amount,
                balanceAfter = balanceAfter,
                requestId = null,
                paymentId = paymentId,
                createdAt = now,
            ),
        )
        return true
    }

    companion object {
        // 계정 하나가 가질 수 있는 잔액의 상한.
        const val MAX_BALANCE = 10_000_000L
    }
}
