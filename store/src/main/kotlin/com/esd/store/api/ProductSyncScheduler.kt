package com.esd.store.api

import com.esd.store.application.SyncProducts
import com.esd.store.domain.CatalogUnavailableException
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled

// Presentation 레이어. HTTP 요청 대신 시간이 Business를 호출한다.
// 기동 직후 한 번, 그 뒤로는 회차가 끝나고 store.sync.interval마다 동기화를 돌린다.
// 스케줄러 스레드는 하나라 회차가 겹치지 않는다. store.sync.enabled=false면 이 빈을 만들지 않는다.
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty("store.sync.enabled", havingValue = "true", matchIfMissing = true)
class ProductSyncScheduler(
    private val syncProducts: SyncProducts,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Scheduled(fixedDelayString = "\${store.sync.interval:10s}")
    fun run() {
        try {
            val result = syncProducts.execute()
            if (result.applied > 0) {
                log.info("상품 사본 동기화: 읽음 {}, 반영 {}", result.scanned, result.applied)
            }
        } catch (e: CatalogUnavailableException) {
            // 원인은 HttpCatalogProductReader가 이미 로그에 남겼다. 다음 회차에 다시 시도한다.
            log.warn("상품 사본 동기화를 중단했다. 다음 회차에 다시 시도한다.")
        } catch (e: Exception) {
            log.error("상품 사본 동기화 중 예상하지 못한 오류", e)
        }
    }
}
