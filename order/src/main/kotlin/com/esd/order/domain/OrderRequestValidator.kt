package com.esd.order.domain

import org.springframework.stereotype.Component

// Implement 레이어. 주문 요청의 입력 규칙을 확인한다.
@Component
class OrderRequestValidator {
    fun validate(requestId: String?, productCode: String?, contentVersion: Long?, amount: Long?): OrderRequest {
        if (requestId == null || !REQUEST_ID.matches(requestId)) {
            throw InvalidOrderRequestException()
        }
        if (productCode == null || !PRODUCT_CODE.matches(productCode)) {
            throw InvalidOrderRequestException()
        }
        if (contentVersion == null || contentVersion < 1) {
            throw InvalidOrderRequestException()
        }
        if (amount == null || amount < 0) {
            throw InvalidOrderRequestException()
        }
        // 대소문자만 다른 UUID를 같은 키로 본다.
        return OrderRequest(requestId.lowercase(), productCode, contentVersion, amount)
    }

    companion object {
        private val REQUEST_ID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

        // studio가 상품 코드에 거는 규칙과 같다.
        private val PRODUCT_CODE = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,49}$")
    }
}
