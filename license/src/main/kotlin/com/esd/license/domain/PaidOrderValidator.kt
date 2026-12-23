package com.esd.license.domain

import org.springframework.stereotype.Component

// Implement 레이어. order가 알린 결제 완료의 입력을 본다. DB를 쓰지 않는다.
// order가 저장한 값을 그대로 보내므로 정상 흐름에서는 걸리지 않는다. 잘못된 값으로 보유의 근거가 생기지 않게 하는 문이다.
@Component
class PaidOrderValidator {
    // 하나라도 규칙에 맞지 않으면 InvalidPaidOrderException이다.
    fun validate(rawOrderId: String?, rawBuyerId: String?, productCode: String?, title: String?, contentVersion: Long?): PaidOrder {
        val orderId = OrderId.parse(rawOrderId) ?: throw InvalidPaidOrderException()
        val buyerId = AccountId.parse(rawBuyerId) ?: throw InvalidPaidOrderException()
        if (productCode == null || !PRODUCT_CODE.matches(productCode)) {
            throw InvalidPaidOrderException()
        }
        if (title.isNullOrBlank() || title.length > MAX_TITLE_LENGTH) {
            throw InvalidPaidOrderException()
        }
        if (contentVersion == null || contentVersion < 1) {
            throw InvalidPaidOrderException()
        }
        return PaidOrder(orderId, buyerId, productCode, title, contentVersion)
    }

    private companion object {
        // 상품 코드의 규칙. order, catalog와 같다.
        val PRODUCT_CODE = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,49}$")

        // 제목의 상한. order의 주문에 저장되는 길이와 같다.
        const val MAX_TITLE_LENGTH = 200
    }
}
