package com.esd.payment.api

import com.esd.payment.application.ChargeWallet
import com.esd.payment.application.GetMyWallet
import com.esd.payment.domain.WalletEntry
import java.time.Instant
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 요청을 받아 Business에 넘기고 응답을 만든다. 기능 하나에 Business 클래스 하나가 대응한다.
// 누가 호출할 수 있는지는 여기에 적지 않는다. SecurityConfiguration에 경로별로 모여 있다(구매자만).
// @AuthenticationPrincipal은 Security가 내부 토큰에서 확인해 둔 "요청한 계정"을 받는다.
@RestController
class WalletController(
    private val getMyWallet: GetMyWallet,
    private val chargeWallet: ChargeWallet,
) {
    // 내 잔액. 한 번도 충전하지 않았으면 0이다.
    @GetMapping("/wallet")
    fun get(@AuthenticationPrincipal buyer: AccountCaller): WalletResponse = WalletResponse(getMyWallet.execute(buyer.accountId).balance)

    // 새 충전이면 201, 같은 requestId의 충전이 이미 있어 그것을 돌려주면 200이다.
    @PostMapping("/wallet/charges")
    fun charge(@AuthenticationPrincipal buyer: AccountCaller, @RequestBody request: ChargeBody): ResponseEntity<ChargeResponse> {
        val result = chargeWallet.execute(buyer.accountId, request.requestId, request.amount)
        val status = if (result.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(ChargeResponse.from(result.entry))
    }
}

data class WalletResponse(
    val balance: Long,
)

// 값이 빠진 요청을 PAYMENT-003으로 응답하려고 모두 nullable로 받는다. 규칙은 ChargeRequestValidator에 있다.
class ChargeBody(
    // 구매자가 만든 멱등 키(UUID). 같은 값으로 다시 보내면 한 번만 충전된다.
    val requestId: String?,
    val amount: Long?,
)

data class ChargeResponse(
    val id: String,
    val requestId: String,
    val amount: Long,
    // 이 충전을 반영한 뒤의 잔액. 재요청에도 그때의 값을 그대로 응답한다. 지금 잔액은 GET /wallet으로 읽는다.
    val balanceAfter: Long,
    val createdAt: Instant,
) {
    companion object {
        fun from(entry: WalletEntry): ChargeResponse = ChargeResponse(
            id = entry.id.value,
            // 충전의 원장에는 멱등 키가 항상 있다.
            requestId = checkNotNull(entry.requestId),
            amount = entry.amount,
            balanceAfter = entry.balanceAfter,
            createdAt = entry.createdAt,
        )
    }
}
