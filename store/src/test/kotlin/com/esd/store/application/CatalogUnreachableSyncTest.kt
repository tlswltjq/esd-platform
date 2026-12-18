package com.esd.store.application

import com.esd.store.PostgresTestConfiguration
import com.esd.store.domain.CatalogUnavailableException
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import

// catalog가 떠 있지 않을 때를 본다. 가짜 catalog를 세우지 않아, 테스트 기본 주소(아무도 듣지 않는 포트)를 호출한다.
@Tag("db")
@Import(PostgresTestConfiguration::class)
@SpringBootTest
class CatalogUnreachableSyncTest(
    @param:Autowired private val syncProducts: SyncProducts,
) {
    @Test
    @DisplayName("catalog에 연결하지 못하면 회차를 중단한다")
    fun abortsWhenCatalogIsDown() {
        assertThrows(CatalogUnavailableException::class.java) { syncProducts.execute() }
    }
}
