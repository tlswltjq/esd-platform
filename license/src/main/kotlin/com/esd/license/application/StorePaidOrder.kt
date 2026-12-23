package com.esd.license.application

import com.esd.license.domain.PaidOrderValidator
import com.esd.license.domain.PurchaseStorer
import org.springframework.stereotype.Service

// Business 레이어. order가 알린 결제 완료로 구매분을 보관함에 넣는다.
@Service
class StorePaidOrder(
    private val paidOrderValidator: PaidOrderValidator,
    private val purchaseStorer: PurchaseStorer,
) {
    // 트랜잭션을 열지 않는다. DB 쓰기는 구매분 저장 하나뿐이라 묶을 것이 없다.
    // 멱등하다. 같은 주문의 결제 완료를 다시 받으면 유일 제약(order_id)에 걸려 그대로 끝난다.
    fun execute(orderId: String?, buyerId: String?, productCode: String?, title: String?, contentVersion: Long?) {
        val paidOrder = paidOrderValidator.validate(orderId, buyerId, productCode, title, contentVersion)
        purchaseStorer.store(paidOrder)
    }
}
