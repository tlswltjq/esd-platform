package com.esd.license.domain

import com.esd.license.storage.LicenseRepository
import java.time.Clock
import java.time.Instant
import org.springframework.stereotype.Component

// Implement 레이어. 결제된 주문의 구매분을 보관함에 넣는다(purchase = 구매분, store = 넣어 두다).
// 주문 하나에 구매분은 하나다. 같은 주문을 다시 받으면 넣지 않는다.
@Component
class PurchaseStorer(
    private val licenseRepository: LicenseRepository,
    private val clock: Clock,
) {
    // 그 주문의 구매분을 STORED로 저장한다. 넣었으면 true, 그 주문의 구매분이 이미 있으면 false다.
    // 이미 가진 게임인지는 보지 않는다. 같은 게임을 다시 산 구매분도 보관함에 들어가고, 가졌는지는 등록할 때 본다.
    // 먼저 조회하지 않고 넣는다. 동시에 온 같은 주문도 유일 제약(order_id)이 하나만 통과시킨다.
    fun store(paidOrder: PaidOrder): Boolean {
        val license = License(
            id = LicenseId.generate(),
            buyerId = paidOrder.buyerId,
            productCode = paidOrder.productCode,
            title = paidOrder.title,
            contentVersion = paidOrder.contentVersion,
            orderId = paidOrder.orderId,
            status = LicenseStatus.STORED,
            // DB(datetime(6))는 마이크로초까지 담는다. Clock이 그 단위로 준다.
            acquiredAt = Instant.now(clock),
        )
        return try {
            licenseRepository.append(license)
            true
        } catch (e: DuplicateOrderLicenseException) {
            false
        }
    }
}
