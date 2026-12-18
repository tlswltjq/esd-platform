package com.esd.store.api

import com.esd.store.FakeCatalog
import com.esd.store.FakeCatalogConfiguration
import com.esd.store.PostgresTestConfiguration
import com.esd.store.storage.StoreProductRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import

// 주기 동기화를 켜고 본다. 간격은 200ms다.
@Tag("db")
@Import(PostgresTestConfiguration::class, FakeCatalogConfiguration::class)
@SpringBootTest(properties = ["store.sync.enabled=true", "store.sync.interval=200ms"])
class ProductSyncSchedulerTest(
    @param:Autowired private val storeProductRepository: StoreProductRepository,
) {
    @Test
    @DisplayName("주기마다 동기화가 돌아, catalog에 생긴 상품과 오른 버전이 사본에 반영된다. catalog가 실패해도 다음 회차가 돈다")
    fun syncsPeriodically() {
        FakeCatalog.reset()
        FakeCatalog.put(FakeCatalog.Product("sched-a", 3))
        awaitVersion("sched-a", 3)

        FakeCatalog.failWith = 500
        Thread.sleep(500)
        FakeCatalog.failWith = 0
        FakeCatalog.put(FakeCatalog.Product("sched-a", 4))
        awaitVersion("sched-a", 4)
    }

    private fun awaitVersion(productCode: String, version: Long) {
        val deadline = System.currentTimeMillis() + 10_000
        var current: Long? = null
        while (System.currentTimeMillis() < deadline) {
            current = storeProductRepository.findById(productCode).map { it.contentVersion }.orElse(null)
            if (current == version) {
                return
            }
            Thread.sleep(50)
        }
        assertEquals(version, current, "$productCode 의 사본 버전")
    }
}
