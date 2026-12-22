package com.esd.license.storage

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

// DB가 계산하는 column registered는 여기에 두지 않는다. 유일 제약에만 쓰이고 앱은 읽지 않는다.
@Entity
@Table(name = "license")
class LicenseEntity(
    // 앱이 만든 값을 그대로 쓴다. DB가 번호를 매기지 않는다.
    // id가 미리 있어 JPA는 새 행인지 알 수 없다. 그래서 새 행은 LicenseRepository가 EntityManager.persist로 넣는다.
    @Id
    @Column(name = "id", nullable = false, length = 36)
    val licenseId: String,

    @Column(name = "buyer_id", nullable = false, length = 36)
    val buyerId: String,

    @Column(name = "product_code", nullable = false, length = 50)
    val productCode: String,

    @Column(name = "title", nullable = false, length = 200)
    val title: String,

    @Column(name = "content_version", nullable = false)
    val contentVersion: Long,

    @Column(name = "order_id", nullable = false, length = 36)
    val orderId: String,

    @Column(name = "status", nullable = false, length = 20)
    var status: String,

    @Column(name = "acquired_at", nullable = false)
    val acquiredAt: Instant,

    @Column(name = "registered_at")
    var registeredAt: Instant? = null,
) {
    companion object {
        // V1__create_license.sql의 유일 제약 이름. 제약 위반이 같은 주문의 중복인지 알아보는 데 쓴다.
        const val UNIQUE_ORDER_CONSTRAINT = "uq_license_order"

        // 같은 파일의 유일 제약 이름. 제약 위반이 "같은 게임을 이미 등록했다"인지 알아보는 데 쓴다.
        const val UNIQUE_REGISTERED_CONSTRAINT = "uq_license_registered"
    }
}
