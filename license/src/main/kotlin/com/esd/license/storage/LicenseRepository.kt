package com.esd.license.storage

import com.esd.license.domain.AccountId
import com.esd.license.domain.AlreadyOwnedException
import com.esd.license.domain.DuplicateOrderLicenseException
import com.esd.license.domain.License
import com.esd.license.domain.LicenseId
import com.esd.license.domain.LicenseStatus
import com.esd.license.domain.OrderId
import com.esd.license.domain.PageQuery
import jakarta.persistence.EntityManager
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Repository
import org.springframework.transaction.support.TransactionTemplate

// Data Access 레이어. 구매분의 저장소다. table license를 읽고 쓴다.
// domain 값(License)을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
@Repository
class LicenseRepository(
    private val licenseJpaRepository: LicenseJpaRepository,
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

    // 그 구매자의 보관함(STORED)을 최근 순으로 한 페이지 읽는다. 저장한 시각이 같으면 id 역순이다.
    fun findStoredPage(buyerId: AccountId, query: PageQuery): StoredLicenses {
        val sort = Sort.by(Sort.Order.desc("acquiredAt"), Sort.Order.desc("licenseId"))
        val page = licenseJpaRepository.findByBuyerIdAndStatus(
            buyerId.value,
            LicenseStatus.STORED.name,
            PageRequest.of(query.page, query.size, sort),
        )
        return StoredLicenses(page.content.map { it.toLicense() }, page.totalElements)
    }

    // 준 상품 코드 가운데 그 구매자가 등록한 구매분이 있는 것.
    fun findRegisteredProductCodes(buyerId: AccountId, productCodes: Set<String>): Set<String> =
        if (productCodes.isEmpty()) emptySet() else licenseJpaRepository.findRegisteredProductCodes(buyerId.value, productCodes).toSet()

    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 구매분의 다른 등록은 여기서 기다린다.
    // 잠금 조회라 지금 값을 본다. 구매자는 가리지 않는다. 호출한 쪽이 확인한다.
    fun lock(licenseId: LicenseId): License? = licenseJpaRepository.findForUpdate(licenseId.value)?.toLicense()

    // 바뀔 수 있는 값(상태, 등록한 시각)을 저장한다. lock으로 잠근 구매분을 같은 트랜잭션에서 넘긴다.
    // 그 구매자가 같은 상품의 등록된 구매분을 이미 가졌으면 AlreadyOwnedException이다.
    fun update(license: License) {
        val entity = licenseJpaRepository.findById(license.id.value).orElseThrow { IllegalStateException("잠근 구매분이 없다") }
        entity.status = license.status.name
        entity.registeredAt = license.registeredAt
        try {
            // 유일 제약 위반을 여기서 알아채려고 바로 DB에 보낸다.
            licenseJpaRepository.flush()
        } catch (e: DataIntegrityViolationException) {
            val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
            if (violated.contains(LicenseEntity.UNIQUE_REGISTERED_CONSTRAINT)) {
                throw AlreadyOwnedException()
            }
            throw e
        }
    }

    private fun LicenseEntity.toLicense(): License = License(
        id = LicenseId(licenseId),
        buyerId = AccountId(buyerId),
        productCode = productCode,
        title = title,
        contentVersion = contentVersion,
        orderId = OrderId(orderId),
        status = LicenseStatus.valueOf(status),
        acquiredAt = acquiredAt,
        registeredAt = registeredAt,
    )
}

// 보관함의 한 페이지와 전체 수. 등록할 수 있는지는 StorageReader가 붙인다.
data class StoredLicenses(
    val items: List<License>,
    val total: Long,
)
