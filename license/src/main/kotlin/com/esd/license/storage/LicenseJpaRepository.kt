package com.esd.license.storage

import jakarta.persistence.LockModeType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface LicenseJpaRepository : JpaRepository<LicenseEntity, String> {
    fun findByBuyerIdAndStatus(buyerId: String, status: String, pageable: Pageable): Page<LicenseEntity>

    @Query(
        "select distinct l.productCode from LicenseEntity l " +
            "where l.buyerId = :buyerId and l.status = 'REGISTERED' and l.productCode in :productCodes",
    )
    fun findRegisteredProductCodes(@Param("buyerId") buyerId: String, @Param("productCodes") productCodes: Collection<String>): List<String>

    // select ... for update. primary key로 한 행만 잠근다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from LicenseEntity l where l.licenseId = :licenseId")
    fun findForUpdate(@Param("licenseId") licenseId: String): LicenseEntity?
}
