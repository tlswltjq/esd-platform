package com.esd.license.application

import com.esd.license.domain.AccountId
import com.esd.license.domain.License
import com.esd.license.domain.PurchaseRegistrar
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 구매자가 보관함의 구매분을 등록한다. 등록하면 그 게임의 보유권이 된다.
@Service
class RegisterPurchase(
    private val purchaseRegistrar: PurchaseRegistrar,
) {
    // 멱등하다. 이미 등록한 구매분을 다시 요청하면 그대로 돌려준다.
    @Transactional
    fun execute(buyerId: AccountId, licenseId: String): License = purchaseRegistrar.register(buyerId, licenseId)
}
