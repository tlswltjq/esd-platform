package com.esd.license.storage

import com.esd.license.domain.DuplicateOrderLicenseException
import com.esd.license.domain.License
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Repository

// Data Access 레이어. 구매분의 저장소다. table license를 읽고 쓴다.
// domain 값(License)을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
@Repository
class LicenseRepository(
    private val licenseJpaRepository: LicenseJpaRepository,
) {
    // 새 구매분을 저장한다. 그 주문의 구매분이 이미 있으면 DuplicateOrderLicenseException이다.
    fun append(license: License) {
        val entity = LicenseEntity(
            licenseId = license.id.value,
            buyerId = license.buyerId.value,
            productCode = license.productCode,
            title = license.title,
            contentVersion = license.contentVersion,
            orderId = license.orderId.value,
            status = license.status.name,
            acquiredAt = license.acquiredAt,
            registeredAt = license.registeredAt,
        )
        try {
            // 유일 제약 위반을 여기서 알아채려고 바로 DB에 보낸다. 이 저장 하나가 트랜잭션이다.
            licenseJpaRepository.saveAndFlush(entity)
        } catch (e: DataIntegrityViolationException) {
            val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
            if (violated.contains(LicenseEntity.UNIQUE_ORDER_CONSTRAINT)) {
                throw DuplicateOrderLicenseException()
            }
            throw e
        }
    }
}
