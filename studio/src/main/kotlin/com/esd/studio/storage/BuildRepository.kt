package com.esd.studio.storage

import org.springframework.data.jpa.repository.JpaRepository

interface BuildRepository : JpaRepository<BuildEntity, String> {
    fun existsByProjectIdAndVersion(projectId: String, version: String): Boolean
}
