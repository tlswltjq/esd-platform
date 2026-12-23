package com.esd.payment.domain

import com.esd.payment.storage.WalletRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 계정의 잔액 행을 만든다(opener = 여는 것. 지갑을 연다).
// 충전할 때만 쓴다. 결제는 잔액 행을 만들지 않는다(없으면 잔액 부족이다).
// 잔액을 바꾸는 트랜잭션(WalletBalanceChanger)과 따로 커밋한다. 그래서 그 트랜잭션을 열기 전에 부른다.
// 잔액 0인 행은 먼저 커밋돼도 뜻이 없다. 뒤의 일이 실패해도 남겨 둔다.
@Component
class WalletOpener(
    private val walletRepository: WalletRepository,
    private val clock: Clock,
) {
    // 그 계정의 잔액 행이 없으면 잔액 0으로 만든다. 있으면 아무것도 하지 않는다.
    // 같은 계정의 첫 요청이 동시에 와도 행은 하나다. 늦은 쪽의 저장은 유일 제약에 걸리고 그대로 넘어간다.
    // 먼저 있는지 보는 것은 저장을 줄이려는 것이다. 첫 요청 뒤로는 조회 한 번으로 끝난다.
    fun openIfAbsent(accountId: AccountId) {
        if (walletRepository.exists(accountId)) {
            return
        }
        walletRepository.appendIfAbsent(accountId, Instant.now(clock))
    }
}
