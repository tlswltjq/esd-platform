package com.esd.license.storage

import org.springframework.data.jpa.repository.JpaRepository

interface LicenseJpaRepository : JpaRepository<LicenseEntity, String>
