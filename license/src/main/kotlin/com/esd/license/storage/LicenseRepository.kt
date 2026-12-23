package com.esd.license.storage

import com.esd.license.domain.DuplicateOrderLicenseException
import com.esd.license.domain.License
import jakarta.persistence.EntityManager
import org.hibernate.exception.ConstraintViolationException
import org.springframework.stereotype.Repository
import org.springframework.transaction.support.TransactionTemplate

// Data Access 레이어. 구매분의 저장소다. table license를 읽고 쓴다.
// domain 값(License)을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
@Repository
class LicenseRepository(
    private val entityManager: EntityManager,
    private val transactionTemplate: TransactionTemplate,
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
            // 저장 하나가 트랜잭션이다. 유일 제약 위반을 여기서 알아채려고 그 안에서 바로 DB에 보낸다(flush).
            // 새 행이라 persist로 넣는다. save는 id가 있는 Entity를 기존 행으로 보고 먼저 조회한다(merge).
            transactionTemplate.executeWithoutResult {
                entityManager.persist(entity)
                entityManager.flush()
            }
        } catch (e: RuntimeException) {
            // 트랜잭션이 rollback된 뒤다. 그 주문의 구매분이 이미 있다는 위반만 바꾸고 나머지는 그대로 던진다.
            val violated = generateSequence<Throwable>(e) { it.cause }
                .filterIsInstance<ConstraintViolationException>().firstOrNull()?.constraintName.orEmpty()
            if (violated.contains(LicenseEntity.UNIQUE_ORDER_CONSTRAINT)) {
                throw DuplicateOrderLicenseException()
            }
            throw e
        }
    }
}
