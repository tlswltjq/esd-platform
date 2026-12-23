package com.esd.license.domain

import java.time.Instant

// 구매분. 결제된 주문 하나로 생긴다. 보관함에 있다가 구매자가 등록하면 보유권이 된다.
// productCode, title, contentVersion은 주문에 저장돼 있던 구매 시점의 값이다. 이후 상품이 바뀌어도 그대로다.
data class License(
    val id: LicenseId,
    val buyerId: AccountId,
    val productCode: String,
    val title: String,
    // 기록이다. 이후 버전도 같은 보유권으로 받는다.
    val contentVersion: Long,
    // 이 구매분을 만든 주문. 주문 하나에 구매분은 하나다.
    val orderId: OrderId,
    val status: LicenseStatus,
    // license가 이 구매분을 저장한 시각.
    val acquiredAt: Instant,
    // 구매자가 등록한 시각. 등록하기 전에는 없다.
    val registeredAt: Instant? = null,
) {
    // 등록된 구매분. 보관함에 있던 것만 넘긴다.
    fun registered(now: Instant): License = copy(status = LicenseStatus.REGISTERED, registeredAt = now)
}

// STORED -> REGISTERED.
enum class LicenseStatus {
    // 보관함에 있다. 아직 보유권이 아니다.
    STORED,

    // 등록됐다. 보유권이다. 구매자는 상품 하나에 등록된 구매분을 하나만 가진다.
    REGISTERED,
}

// 검증을 거친 결제 완료(PaidOrderValidator). order가 order.order-paid로 알린 것이다.
data class PaidOrder(
    val orderId: OrderId,
    val buyerId: AccountId,
    val productCode: String,
    val title: String,
    val contentVersion: Long,
)
